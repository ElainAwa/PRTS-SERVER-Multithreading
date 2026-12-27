/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Serializes Higher Logistics Patch SharedArrivalBaselines updates and stale resets so parallel
 * Packager workers never race on the non-volatile stale flag or unsynchronized baseline maps. */
@LoadIfMod(modid = "createhigherlogisticspatch", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "io.github.nbcss.higherlogisticspatch.helper.SharedArrivalBaselines", remap = false)
public abstract class PrtsHlpSharedArrivalBaselinesConcurrentMixin {

    @Unique
    private static final Object PRTS_LOCK = new Object();

    @WrapMethod(method = "markStale()V", remap = false)
    private static void prts$syncMarkStale(Operation<Void> original) {
        if (!KernelSettings.modParallel()) {
            original.call();
            return;
        }
        synchronized (PRTS_LOCK) {
            original.call();
        }
    }

    @WrapMethod(
        method = "creditAndUpdate(Lcom/simibubi/create/content/logistics/packagerLink/RequestPromiseQueue;Lio/github/nbcss/higherlogisticspatch/helper/SharedArrivalBaselines$Key;Lcom/simibubi/create/content/logistics/packager/InventorySummary;)V",
        remap = false
    )
    private static void prts$syncCreditAndUpdate(
        @Coerce Object queue, @Coerce Object key, @Coerce Object current, Operation<Void> original) {
        if (!KernelSettings.modParallel()) {
            original.call(queue, key, current);
            return;
        }
        synchronized (PRTS_LOCK) {
            original.call(queue, key, current);
        }
    }
}
