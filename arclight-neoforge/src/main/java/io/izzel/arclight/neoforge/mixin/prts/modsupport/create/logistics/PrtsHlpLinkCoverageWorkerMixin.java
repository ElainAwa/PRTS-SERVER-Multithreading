/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Allows PRTS worker threads to evaluate Higher Logistics Patch LinkCoverage snapshots and
 * invalidations instead of stamping every worker-built InventorySummary as UNKNOWN. */
@LoadIfMod(modid = "createhigherlogisticspatch", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "io.github.nbcss.higherlogisticspatch.helper.LinkCoverage", remap = false)
public abstract class PrtsHlpLinkCoverageWorkerMixin {

    @WrapOperation(
        method = {
            "snapshot(Ljava/util/UUID;Ljava/util/Collection;)Lio/github/nbcss/higherlogisticspatch/api/NetworkAvailability;",
            "invalidate(Ljava/util/UUID;)V"
        },
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;isSameThread()Z"
        ),
        remap = false
    )
    private static boolean prts$allowWorkerThreadCoverage(
        MinecraftServer server, Operation<Boolean> original) {
        if (original.call(server)) {
            return true;
        }
        return KernelSettings.modParallel()
            && (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread || ModWaveScope.active());
    }
}
