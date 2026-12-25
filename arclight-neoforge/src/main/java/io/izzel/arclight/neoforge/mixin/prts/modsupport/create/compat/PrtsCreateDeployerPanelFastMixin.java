/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Eliminates per-tick Stream and ArrayList allocations inside Deployer's FactoryPanelBehaviour
 * connection scan when a factory gauge has no incoming panel, link, or extra connections. */
@LoadIfMod(modid = "deployer", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.factoryBoard.FactoryPanelBehaviour",
    priority = 1500, remap = false)
public abstract class PrtsCreateDeployerPanelFastMixin {

    @Shadow(remap = false)
    public Map<?, ?> targetedBy;

    @Shadow(remap = false)
    public Map<?, ?> targetedByLinks;

    @Inject(
        method = "getAllValuesWithSource(Lnet/liukrast/deployer/lib/logistics/board/connection/PanelConnection;)Ljava/util/List;",
        at = @At("HEAD"),
        cancellable = true,
        require = 0,
        expect = 1,
        remap = false)
    private void prts$shortCircuitEmptyPanelConnections(@Coerce Object connection,
                                                        CallbackInfoReturnable<List<?>> cir) {
        if (!KernelSettings.modParallelFast()) {
            return;
        }
        if ((this.targetedBy == null || this.targetedBy.isEmpty())
            && (this.targetedByLinks == null || this.targetedByLinks.isEmpty())
            && PrtsModConcurrency.isDeployerPanelExtraEmpty((Object) this)) {
            cir.setReturnValue(Collections.emptyList());
        }
    }
}
