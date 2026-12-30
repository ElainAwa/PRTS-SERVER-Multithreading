/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.machinopolis;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Upgrades Machinopolis ArtillerySavedData lookup maps to ConcurrentHashMap and serializes
 * multi-map add/remove mutations so concurrent artilleryman workers never race binding changes. */
@LoadIfMod(modid = "machinopolis", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.zanghero.machinopolis.compat.scguns.artillery.binding.ArtillerySavedData", remap = false)
public abstract class PrtsMachinopolisArtillerySavedDataMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private Map<Object, Object> turrets;

    @Shadow(remap = false)
    @Mutable
    @Final
    private Map<Object, Object> citizens;

    @Shadow(remap = false)
    @Mutable
    @Final
    private Map<Object, Object> towers;

    @Inject(method = "<init>()V", at = @At("RETURN"), remap = false)
    private void prts$concurrentBindingMaps(CallbackInfo ci) {
        this.turrets = new ConcurrentHashMap<>();
        this.citizens = new ConcurrentHashMap<>();
        this.towers = new ConcurrentHashMap<>();
    }

    @WrapMethod(
        method = "add(Lcom/zanghero/machinopolis/compat/scguns/artillery/binding/ArtilleryBinding;)Z",
        remap = false
    )
    private boolean prts$syncAddBinding(@Coerce Object binding, Operation<Boolean> original) {
        synchronized (this) {
            return original.call(binding);
        }
    }

    @WrapMethod(
        method = "remove(Lcom/zanghero/machinopolis/compat/scguns/artillery/binding/ArtilleryBinding;)V",
        remap = false
    )
    private void prts$syncRemoveBinding(@Coerce Object binding, Operation<Void> original) {
        synchronized (this) {
            original.call(binding);
        }
    }
}
