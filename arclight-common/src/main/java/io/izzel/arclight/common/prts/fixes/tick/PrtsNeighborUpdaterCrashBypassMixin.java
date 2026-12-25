/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.CrashReport;
import net.minecraft.world.level.redstone.NeighborUpdater;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets controlled worker conflict and preheat signals bypass CrashReport wrapping in NeighborUpdater. */
@Mixin(NeighborUpdater.class)
public interface PrtsNeighborUpdaterCrashBypassMixin {

    @WrapOperation(method = "executeUpdate", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/CrashReport;forThrowable(Ljava/lang/Throwable;Ljava/lang/String;)Lnet/minecraft/CrashReport;"))
    private static CrashReport prts$bypassCrashReportForWorkerSignals(Throwable thrown, String title,
                                                                      Operation<CrashReport> original) {
        if (ModWaveScope.active()
            || BlockEntityParallelRuntime.active()
            || TickParallelRuntime.active()
            || Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            ModWaveScope.CrossIslandWriteException cross = ModWaveScope.unwrapCrossIslandWrite(thrown);
            if (cross != null) {
                throw cross;
            }
            OwnerReadDemand.ColdChunkPendingSignal cold = OwnerReadDemand.unwrapColdChunkPending(thrown);
            if (cold != null) {
                throw cold;
            }
        }
        return original.call(thrown, title);
    }
}
