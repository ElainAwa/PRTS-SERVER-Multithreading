/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkBridge;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.paper.chunk.PaperChunkFutureInvoker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Chunk;

import java.util.concurrent.CompletableFuture;

public final class PaperChunkLoads {

    private PaperChunkLoads() {
    }

    public static CompletableFuture<Chunk> load(ServerLevel level, int x, int z, boolean generate) {
        return load(level, x, z, generate, false);
    }

    public static CompletableFuture<Chunk> load(ServerLevel level, int x, int z, boolean generate, boolean urgent) {
        ServerChunkCache cache = level.getChunkSource();
        MinecraftServer server = level.getServer();
        String worldId = urgent ? level.dimension().location().toString() : null;
        long chunkPos = ChunkPos.asLong(x, z);
        if (urgent) {
            // The parallel generator promotes marked chunks; vanilla still loads through the same future.
            ChunkParallelRuntime.instance().markUrgent(worldId, chunkPos);
        }
        CompletableFuture<ChunkResult<ChunkAccess>> started;
        try {
            if (server.isSameThread()) {
                // getChunkFuture blocks the main thread until the chunk is done.
                started = ((PaperChunkFutureInvoker) cache).paper$getChunkFutureMainThread(
                    x, z, ChunkStatus.FULL, generate);
            } else {
                started = cache.getChunkFuture(x, z, ChunkStatus.FULL, generate);
            }
        } catch (RuntimeException ex) {
            if (urgent) {
                ChunkParallelRuntime.instance().unmarkUrgent(worldId, chunkPos);
            }
            throw ex;
        }
        if (started == null) {
            if (urgent) {
                ChunkParallelRuntime.instance().unmarkUrgent(worldId, chunkPos);
            }
            return CompletableFuture.completedFuture(null);
        }
        if (urgent) {
            started.whenComplete((result, error) ->
                ChunkParallelRuntime.instance().unmarkUrgent(worldId, chunkPos));
        }
        return bukkitChunk(server, started);
    }

    private static CompletableFuture<Chunk> bukkitChunk(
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
}
