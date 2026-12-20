/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Tracks monotonic holder generations on {@link GenerationChunkHolder} across pending-future clears. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(GenerationChunkHolder.class)
public abstract class PrtsGenerationChunkHolderMixin implements ChunkParallelRuntime.HolderGeneration {

    @Shadow
    @Final
    private AtomicReferenceArray<CompletableFuture<ChunkResult<ChunkAccess>>> futures;

    @Shadow
    private void failAndClearPendingFuture(int index, CompletableFuture<ChunkResult<ChunkAccess>> future) {
        throw new AssertionError();
    }

    @Unique
    private final AtomicLong prts$holderGen = new AtomicLong(1L);

    @Override
    public long prts$holderGen() {
        return this.prts$holderGen.get();
    }

    @Override
    public long prts$advanceHolderGen() {
        return this.prts$holderGen.incrementAndGet();
    }

    @Override
    public void prts$failIncompleteStatus(Object status) {
        if (!(status instanceof ChunkStatus target)) {
            return;
        }
        int idx = target.getIndex();
        if (idx < 0 || idx >= this.futures.length()) {
            return;
        }
        CompletableFuture<ChunkResult<ChunkAccess>> future = this.futures.get(idx);
        if (future != null && !future.isDone()) {
            this.failAndClearPendingFuture(idx, future);
        }
    }

    @Inject(method = "failAndClearPendingFuturesBetween", at = @At("HEAD"), require = 1)
    private void prts$advanceOnPendingClear(ChunkStatus highestAllowed, ChunkStatus previousAllowed, CallbackInfo ci) {
        this.prts$holderGen.incrementAndGet();
    }
}
