package io.izzel.arclight.common.bridge.core.world.level.block.entity;

import org.bukkit.potion.PotionEffect;

public interface BeaconBlockEntityBridge {

    PotionEffect bridge$getPrimaryEffect();

    PotionEffect bridge$getSecondaryEffect();

    default double bridge$getEffectRange() {
        return -1;
    }

    default void bridge$setEffectRange(double range) {
    }

    default void bridge$resetEffectRange() {
    }
}
