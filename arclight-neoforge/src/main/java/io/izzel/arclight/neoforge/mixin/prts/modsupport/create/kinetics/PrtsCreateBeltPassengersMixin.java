/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Initializes BeltBlockEntity.passengers with ConcurrentHashMap so concurrent entity collision and
 * belt ticking never race on lazy HashMap creation or iteration. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.belt.BeltBlockEntity", remap = false)
public abstract class PrtsCreateBeltPassengersMixin {

    @Shadow(remap = false)
    public Map<Object, Object> passengers;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentPassengersMap(CallbackInfo ci) {
        this.passengers = new ConcurrentHashMap<>();
    }
}
