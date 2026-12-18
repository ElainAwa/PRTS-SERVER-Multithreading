/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.paper;

import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkBridge;
import io.izzel.arclight.common.mixin.paper.PaperChunkFutureInvoker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Starts a chunk load and completes the Bukkit result on the server thread.
 */
public final class PaperChunkLoads {

    private PaperChunkLoads() {
    }

    public static CompletableFuture<Chunk> load(ServerLevel level, int x, int z, boolean generate) {
        ServerChunkCache cache = level.getChunkSource();
        MinecraftServer server = level.getServer();
        CompletableFuture<ChunkResult<ChunkAccess>> started;
        if (server.isSameThread()) {
            // getChunkFuture blocks the main thread until the chunk is done.
            started = ((PaperChunkFutureInvoker) cache).paper$getChunkFutureMainThread(
                x, z, ChunkStatus.FULL, generate);
        } else {
            started = cache.getChunkFuture(x, z, ChunkStatus.FULL, generate);
        }
        return bukkitChunk(server, started);
    }

    /** Completes on the server thread after the chunk future finishes. */
    public static CompletableFuture<Chunk> bukkitChunk(
            MinecraftServer server, CompletableFuture<ChunkResult<ChunkAccess>> existing) {
        if (existing == null) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Chunk> done = new CompletableFuture<>();
        existing.whenComplete((result, error) -> finish(server, done, result, error));
        return done;
    }

    private static void finish(MinecraftServer server, CompletableFuture<Chunk> done,
            ChunkResult<ChunkAccess> result, Throwable error) {
        Runnable complete = () -> {
            if (error != null) {
                done.completeExceptionally(error);
                return;
            }
            done.complete(bukkitChunkOrNull(result));
        };
        if (server == null || server.isSameThread()) {
            complete.run();
            return;
        }
        server.execute(complete);
    }

    private static Chunk bukkitChunkOrNull(ChunkResult<ChunkAccess> result) {
        if (result == null || !result.isSuccess()) {
            return null;
        }
        ChunkAccess access = result.orElse(null);
        if (!(access instanceof LevelChunk chunk)) {
            return null;
        }
        return ((LevelChunkBridge) chunk).bridge$getBukkitChunk();
    }

    /** Accepts the loaded chunk on the server thread and logs a callback failure. */
    public static void whenLoaded(CompletableFuture<Chunk> future, Consumer<? super Chunk> callback) {
        future.thenAccept(callback).exceptionally(PaperChunkLoads::logCallbackFailure);
    }

    private static Void logCallbackFailure(Throwable failure) {
        Bukkit.getLogger().log(Level.WARNING, "Exception in chunk load callback", failure);
        return null;
    }
}
