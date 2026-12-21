/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.world.level.chunk.LevelChunkBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.bukkit.Chunk;

import java.util.concurrent.CompletableFuture;

public final class PaperChunkLoads {

    private PaperChunkLoads() {
    }

    public static CompletableFuture<Chunk> load(
            MinecraftServer server, CompletableFuture<ChunkResult<ChunkAccess>> started) {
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
