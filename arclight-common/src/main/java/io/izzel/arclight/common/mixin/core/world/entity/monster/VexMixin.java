/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.VexBridge;
import io.izzel.arclight.common.mixin.core.world.entity.PathfinderMobMixin;
import net.minecraft.world.entity.monster.Vex;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Vex.class)
public abstract class VexMixin extends PathfinderMobMixin implements VexBridge {

    @Shadow
    private boolean hasLimitedLife;

    @Shadow
    private int limitedLifeTicks;

    @Override
    public boolean bridge$hasLimitedLife() {
        return this.hasLimitedLife;
    }

    @Override
    public void bridge$setHasLimitedLife(boolean hasLimitedLife) {
        this.hasLimitedLife = hasLimitedLife;
    }

    @Override
    public int bridge$getLimitedLifeTicks() {
        return this.limitedLifeTicks;
    }

    @Override
    public void bridge$setLimitedLifeTicks(int ticks) {
        this.limitedLifeTicks = ticks;
    }
}
