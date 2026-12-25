/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes ArmInteractionPoint's cached handler, slot count, and validity checks safely. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint", remap = false)
public abstract class PrtsCreateArmPointBridgeMixin implements PrtsModConcurrency.ArmPointHandlerBridge {

    @Shadow(remap = false)
    public abstract boolean isValid();

    @Override
    public Object prts$getPointHandler(Object arm) {
        return PrtsModConcurrency.armPointGetHandler((Object) this, arm);
    }

    @Override
    public int prts$getPointSlotCount(Object arm) {
        return PrtsModConcurrency.armPointGetSlotCount((Object) this, arm);
    }

    @Override
    public boolean prts$isPointValid() {
        return this.isValid();
    }

    @Override
    public boolean prts$usesDirectItemHandler() {
        return PrtsModConcurrency.isDirectArmInteractionPoint(this.getClass());
    }
}
