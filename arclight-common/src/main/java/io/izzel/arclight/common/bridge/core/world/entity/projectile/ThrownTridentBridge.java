package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import net.minecraft.world.item.ItemStack;

public interface ThrownTridentBridge {

    void bridge$setThrownStack(ItemStack itemStack);

    default boolean bridge$hasDealtDamage() {
        return false;
    }

    default void bridge$setHasDealtDamage(boolean dealtDamage) {
    }

    default boolean bridge$isFoil() {
        return false;
    }

    default void bridge$setFoil(boolean foil) {
    }

    default int bridge$getLoyalty() {
        return 0;
    }

    default void bridge$setLoyalty(byte loyalty) {
    }
}
