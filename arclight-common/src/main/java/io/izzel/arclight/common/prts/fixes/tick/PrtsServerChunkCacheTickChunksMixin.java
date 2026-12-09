/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Batches eligible chunk random ticks inside ServerChunkCache.tickChunks and executes them via
 * TickParallelRuntime's parallel sampling and disjoint 16-color checkerboard waves. */
@Mixin(ServerChunkCache.class)
public abstract class PrtsServerChunkCacheTickChunksMixin {

    @Shadow
    @Final
    public ServerLevel level;

    @Inject(method = "tickChunks()V", at = @At("HEAD"))
    private void prts$beginRandomTickBatch(CallbackInfo ci) {
        TickParallelRuntime.beginRandomTickBatch(this.level);
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V"))
    private void prts$enqueueOrTickChunk(ServerLevel target, LevelChunk chunk, int randomTickSpeed,
                                         Operation<Void> original) {
        if (!TickParallelRuntime.enqueueRandomTickChunk(target, chunk, randomTickSpeed)) {
            original.call(target, chunk, randomTickSpeed);
        }
    }

    @Inject(method = "tickChunks()V", at = @At(value = "CONSTANT", args = "stringValue=customSpawners"))
    private void prts$flushRandomTickBatchBeforeCustomSpawners(CallbackInfo ci) {
        TickParallelRuntime.finishRandomTickBatch(this.level);
    }

    @Inject(method = "tickChunks()V", at = @At("RETURN"))
    private void prts$ensureRandomTickBatchClosed(CallbackInfo ci) {
        TickParallelRuntime.finishRandomTickBatch(this.level);
    }
}
