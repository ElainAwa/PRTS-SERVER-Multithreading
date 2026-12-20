/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.AbstractSkeletonBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.SkeletonBridge;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import org.bukkit.craftbukkit.v.entity.CraftAbstractSkeleton;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.entity.CraftSkeleton;
import org.bukkit.entity.LivingEntity;

public final class PaperSkeletons {

    private PaperSkeletons() {
    }

    public static boolean shouldBurnInDay(CraftAbstractSkeleton skeleton) {
        return ((AbstractSkeletonBridge) skeleton.getHandle()).bridge$shouldBurnInDay();
    }

    public static void setShouldBurnInDay(CraftAbstractSkeleton skeleton, boolean shouldBurnInDay) {
        ((AbstractSkeletonBridge) skeleton.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
    }

    public static void rangedAttack(CraftAbstractSkeleton skeleton, LivingEntity target, float charge) {
        AbstractSkeleton handle = (AbstractSkeleton) skeleton.getHandle();
        handle.performRangedAttack(((CraftLivingEntity) target).getHandle(), charge);
    }

    public static void setChargingAttack(CraftAbstractSkeleton skeleton, boolean charging) {
        skeleton.getHandle().setAggressive(charging);
    }

    public static int inPowderedSnowTime(CraftSkeleton skeleton) {
        return ((SkeletonBridge) skeleton.getHandle()).bridge$getInPowderSnowTime();
    }
}
