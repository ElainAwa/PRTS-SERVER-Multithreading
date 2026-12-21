/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.chunk;

import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.papersupport.PaperChunkLoads;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Mixin(value = CraftWorld.class, remap = false)
public abstract class PaperCraftWorldChunkMixin {

    @Shadow
    public abstract ServerLevel getHandle();

    public CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean generate, boolean urgent) {
        ServerLevel level = this.getHandle();
        String worldId = urgent ? level.dimension().location().toString() : null;
        long chunkPos = ChunkPos.asLong(x, z);
        if (urgent) {
            // The parallel generator promotes marked chunks; vanilla still loads through the same future.
            ChunkParallelRuntime.instance().markUrgent(worldId, chunkPos);
        }
        CompletableFuture<ChunkResult<ChunkAccess>> started;
        try {
            started = start(level, x, z, generate);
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
        return PaperChunkLoads.load(level.getServer(), started);
    }

    private static CompletableFuture<ChunkResult<ChunkAccess>> start(
            ServerLevel level, int x, int z, boolean generate) {
        ServerChunkCache cache = level.getChunkSource();
        if (level.getServer().isSameThread()) {
            // getChunkFuture blocks the main thread until the chunk is done.
            return ((PaperChunkFutureInvoker) cache).paper$getChunkFutureMainThread(
                x, z, ChunkStatus.FULL, generate);
        }
        return cache.getChunkFuture(x, z, ChunkStatus.FULL, generate);
    }

    public int getEntityCount() {
        return ((World) (Object) this).getEntities().size();
    }

    public int getPlayerCount() {
        return ((World) (Object) this).getPlayers().size();
    }

    public int getChunkCount() {
        return ((World) (Object) this).getLoadedChunks().length;
    }

    public Entity getEntity(UUID uuid) {
        if (uuid == null) {
            return null;
        }
        net.minecraft.world.entity.Entity entity = this.getHandle().getEntity(uuid);
        return entity == null ? null
            : ((io.izzel.arclight.common.bridge.core.entity.EntityBridge) entity).bridge$getBukkitEntity();
    }
}
