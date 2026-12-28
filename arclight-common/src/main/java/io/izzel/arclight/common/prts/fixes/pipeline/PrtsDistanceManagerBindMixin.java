/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ChunkTaskPriorityQueueSorter;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.TickingTracker;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;

/**
 * Propagates the owning world identifier into DistanceManager's player-ticket throttler and
 * releases throttler slots once a chunk reaches FULL instead of waiting for 5x5 ENTITY_TICKING
 * promotion across multiple main-thread hops.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(DistanceManager.class)
public abstract class PrtsDistanceManagerBindMixin
        implements ChunkParallelRuntime.WorldScopedQueue,
        OwnerReadDemand.TickingRangeEpochBridge {

    @Shadow
    @Final
    ChunkTaskPriorityQueueSorter ticketThrottler;

    @Shadow
    abstract TickingTracker tickingTracker();

    @Override
    public long prts$tickingRangeEpoch() {
        TickingTracker tracker = this.tickingTracker();
        return (Object) tracker instanceof OwnerReadDemand.TickingRangeEpochBridge bridge
            ? bridge.prts$tickingRangeEpoch() : -1L;
    }

    @Override
    public boolean prts$copyChangedTickingChunksSince(
            long sinceEpoch, it.unimi.dsi.fastutil.longs.LongOpenHashSet out) {
        TickingTracker tracker = this.tickingTracker();
        return (Object) tracker instanceof OwnerReadDemand.TickingRangeEpochBridge bridge
            && bridge.prts$copyChangedTickingChunksSince(sinceEpoch, out);
    }

    @Override
    public void prts$bindWorldId(String worldId) {
        if ((Object) this.ticketThrottler instanceof ChunkParallelRuntime.WorldScopedQueue scoped) {
            scoped.prts$bindWorldId(worldId);
        }
    }

    @WrapOperation(method = "runAllUpdates", require = 1,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkHolder;getEntityTickingChunkFuture()Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<ChunkResult<LevelChunk>> prts$releaseThrottlerAtFull(
            ChunkHolder holder, Operation<CompletableFuture<ChunkResult<LevelChunk>>> original) {
        if (!KernelSettings.chunkParallelFast()) {
            return original.call(holder);
        }
        return holder.getFullChunkFuture();
    }
}
