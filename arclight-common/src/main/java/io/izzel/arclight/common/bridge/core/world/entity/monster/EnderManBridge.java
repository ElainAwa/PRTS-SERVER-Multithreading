package io.izzel.arclight.common.bridge.core.world.entity.monster;

import net.minecraft.world.entity.LivingEntity;

public interface EnderManBridge {

    void bridge$updateTarget(LivingEntity livingEntity);

    default void bridge$setCreepy(boolean creepy) {
    }

    default void bridge$setHasBeenStaredAt(boolean hasBeenStaredAt) {
    }

    default boolean bridge$teleport() {
        return false;
    }
}
