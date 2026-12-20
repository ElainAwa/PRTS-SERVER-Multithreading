/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.EvokerBridge;
import io.izzel.arclight.common.mixin.core.world.entity.raid.RaiderMixin;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.monster.Evoker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Evoker.class)
public abstract class EvokerMixin extends RaiderMixin implements EvokerBridge {

    @Shadow
    abstract Sheep getWololoTarget();

    @Shadow
    abstract void setWololoTarget(Sheep sheep);

    @Override
    public Sheep bridge$getWololoTarget() {
        return this.getWololoTarget();
    }

    @Override
    public void bridge$setWololoTarget(Sheep sheep) {
        this.setWololoTarget(sheep);
    }
}
