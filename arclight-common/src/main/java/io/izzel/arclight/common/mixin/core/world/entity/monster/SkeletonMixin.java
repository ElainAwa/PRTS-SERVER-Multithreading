/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.SkeletonBridge;
import net.minecraft.world.entity.monster.Skeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Skeleton.class)
public abstract class SkeletonMixin extends AbstractSkeletonMixin implements SkeletonBridge {

    @Shadow
    private int inPowderSnowTime;

    @Override
    public int bridge$getInPowderSnowTime() {
        return this.inPowderSnowTime;
    }
}
