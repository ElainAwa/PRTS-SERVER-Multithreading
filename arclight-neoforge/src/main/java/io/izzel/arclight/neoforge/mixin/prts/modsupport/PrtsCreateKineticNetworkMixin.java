/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs Create's KineticNetwork maps with ConcurrentHashMap at construction return so concurrent
 * cross-chunk stress recalculations never throw ConcurrentModificationException. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.KineticNetwork", remap = false)
public abstract class PrtsCreateKineticNetworkMixin {

    @Shadow(remap = false)
    public Map<Object, Float> sources;

    @Shadow(remap = false)
    public Map<Object, Float> members;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentKineticMaps(CallbackInfo ci) {
        this.sources = new ConcurrentHashMap<>();
        this.members = new ConcurrentHashMap<>();
    }
}
