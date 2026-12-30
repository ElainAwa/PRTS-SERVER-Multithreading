/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

/** Exposes the backing BlockEntity and wave metadata slots of RebindableTickingBlockEntityWrapper. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$RebindableTickingBlockEntityWrapper")
public abstract class PrtsRebindableTickingBlockEntityMixin implements BlockEntityParallelRuntime.TickerBridge {

    @Shadow
    private TickingBlockEntity ticker;

    @Unique
    private volatile long prts$lastExecutedSeq = Long.MIN_VALUE;

    @Unique
    private long prts$liveCompatSeq = Long.MIN_VALUE;

    @Unique
    private long prts$cachedWaveId;

    @Unique
    private Object prts$cachedResolvedEntry;

    @Inject(method = "rebind(Lnet/minecraft/world/level/block/entity/TickingBlockEntity;)V", at = @At("HEAD"))
    private void prts$invalidateWaveCacheOnRebind(TickingBlockEntity newTicker, CallbackInfo ci) {
        if (newTicker == this.ticker) {
            return;
        }
        BlockEntity oldBe = this.prts$blockEntity();
        BlockEntity newBe = newTicker instanceof BlockEntityParallelRuntime.TickerBridge tb
            ? tb.prts$blockEntity() : null;
        if (oldBe != null && oldBe == newBe && !oldBe.isRemoved()
                && newTicker != null && !newTicker.isRemoved()) {
            return;
        }
        this.prts$cachedWaveId = 0L;
        this.prts$cachedResolvedEntry = null;
        BlockEntity be = oldBe != null ? oldBe : newBe;
        if (newTicker == null || newTicker.isRemoved()) {
            if (be != null && be.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                BlockEntityParallelRuntime.notifyTickerRemoved(serverLevel);
            }
            return;
        }
        if (be != null && be.getLevel() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            BlockEntityParallelRuntime.notifyTickerRebound(serverLevel);
        } else {
            BlockEntityParallelRuntime.notifyGlobalTickerRebound();
        }
    }

    @Override
    @Nullable
    public BlockEntity prts$blockEntity() {
        return this.ticker instanceof BlockEntityParallelRuntime.TickerBridge tb ? tb.prts$blockEntity() : null;
    }

    @Override
    public long prts$lastExecutedSeq() {
        return this.prts$lastExecutedSeq;
    }

    @Override
    public void prts$setLastExecutedSeq(long seq) {
        this.prts$lastExecutedSeq = seq;
    }

    @Override
    public long prts$liveCompatSeq() {
        return this.prts$liveCompatSeq;
    }

    @Override
    public void prts$setLiveCompatSeq(long seq) {
        this.prts$liveCompatSeq = seq;
    }

    @Override
    public long prts$cachedWaveId() {
        return this.prts$cachedWaveId;
    }

    @Override
    @Nullable
    public Object prts$cachedResolvedEntry() {
        return this.prts$cachedResolvedEntry;
    }

    @Override
    public void prts$setCachedWave(long waveId, @Nullable Object resolvedEntry) {
        this.prts$cachedWaveId = waveId;
        this.prts$cachedResolvedEntry = resolvedEntry;
    }
}
