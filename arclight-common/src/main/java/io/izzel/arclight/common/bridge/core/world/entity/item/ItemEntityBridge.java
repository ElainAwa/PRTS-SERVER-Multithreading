package io.izzel.arclight.common.bridge.core.world.entity.item;

public interface ItemEntityBridge {

    default void bridge$forge$optimization$discardItemEntity() {}

    default int bridge$getHealth() {
        return 5;
    }

    default void bridge$setHealth(int health) {
    }

    default boolean bridge$canMobPickup() {
        return true;
    }

    default void bridge$setCanMobPickup(boolean canMobPickup) {
    }
}
