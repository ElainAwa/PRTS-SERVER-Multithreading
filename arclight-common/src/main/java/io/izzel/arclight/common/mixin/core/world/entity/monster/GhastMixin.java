/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.GhastBridge;
import io.izzel.arclight.common.mixin.core.world.entity.MobMixin;
import net.minecraft.world.entity.monster.Ghast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Ghast.class)
public abstract class GhastMixin extends MobMixin implements GhastBridge {

    @Shadow
    private int explosionPower;

    @Override
    public void bridge$setExplosionPower(int explosionPower) {
        this.explosionPower = explosionPower;
    }
}
