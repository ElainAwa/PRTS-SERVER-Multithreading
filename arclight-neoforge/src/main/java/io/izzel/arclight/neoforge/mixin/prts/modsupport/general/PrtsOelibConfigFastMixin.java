/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.general;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.atomic.AtomicBoolean;

/** Avoids unconditional AtomicBoolean.compareAndSet cacheline bouncing in OELib ConfigUnit.get()
 * after the config unit has already transitioned to loaded=true. */
@LoadIfMod(modid = "oelib", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "cc.sighs.oelib.config.ConfigUnit", remap = false)
public abstract class PrtsOelibConfigFastMixin {

    @WrapOperation(
        method = "get()Ljava/lang/Object;",
        at = @At(
            value = "INVOKE",
            target = "Ljava/util/concurrent/atomic/AtomicBoolean;compareAndSet(ZZ)Z"),
        remap = false)
    private boolean prts$fastLoadedRead(
        AtomicBoolean loaded, boolean expect, boolean update, Operation<Boolean> original) {
        if (!expect && update && loaded.get()) {
            return false;
        }
        return original.call(loaded, expect, update);
    }
}
