/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Slice;

/** Fixes the upstream cache-invalidation guard in Deployer OrderingPanelBehaviour.tickStorageMonitor
 * so it checks lastReportedUnloadedLinks (matching Create FactoryPanelBehaviour) instead of
 * lastReportedLevelInStorage, preventing every stocked panel from invalidating LogisticsManager
 * SUMMARIES on every tick. Bounded by a slice before Cache.invalidate with require=0 so newer
 * upstream versions that already fix the field read remain untouched. */
@LoadIfMod(modid = "deployer", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "net.liukrast.deployer.lib.logistics.board.OrderingPanelBehaviour", remap = false)
public abstract class PrtsDeployerOrderingPanelCacheFixMixin {

    @Shadow(remap = false)
    private int lastReportedUnloadedLinks;

    @WrapOperation(
        method = "tickStorageMonitor()V",
        slice = @Slice(
            to = @At(
                value = "INVOKE",
                target = "Lcom/google/common/cache/Cache;invalidate(Ljava/lang/Object;)V"
            )
        ),
        at = @At(
            value = "FIELD",
            target = "Lnet/liukrast/deployer/lib/logistics/board/OrderingPanelBehaviour;lastReportedLevelInStorage:I",
            opcode = Opcodes.GETFIELD
        ),
        remap = false,
        require = 0,
        expect = 0
    )
    private int prts$readUnloadedLinksForInvalidateGuard(
        @Coerce Object instance, Operation<Integer> original) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return original.call(instance);
        }
        return this.lastReportedUnloadedLinks;
    }
}
