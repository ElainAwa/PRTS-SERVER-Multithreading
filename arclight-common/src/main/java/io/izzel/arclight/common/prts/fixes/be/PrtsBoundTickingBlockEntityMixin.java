/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.be;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.CrashReport;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import javax.annotation.Nullable;

/** Exposes the backing BlockEntity of LevelChunk$BoundTickingBlockEntity for O(1) parallel
 * admission and lets controlled worker control-flow signals bypass CrashReport construction. */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class PrtsBoundTickingBlockEntityMixin implements BlockEntityParallelRuntime.TickerBridge {

    @Shadow
    @Final
    private BlockEntity blockEntity;

    @Override
    @Nullable
    public BlockEntity prts$blockEntity() {
        return this.blockEntity;
    }

    @WrapOperation(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/CrashReport;forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;"))
    private CrashReport prts$bypassCrashReportForWorkerSignals(Throwable thrown, String title,
                                                               Operation<CrashReport> original) {
        ModWaveScope.CrossIslandWriteException cross = ModWaveScope.unwrapCrossIslandWrite(thrown);
        if (cross != null) {
            throw cross;
        }
        OwnerReadDemand.ColdChunkPendingSignal cold = OwnerReadDemand.unwrapColdChunkPending(thrown);
        if (cold != null) {
            throw cold;
        }
        return original.call(thrown, title);
    }
}
