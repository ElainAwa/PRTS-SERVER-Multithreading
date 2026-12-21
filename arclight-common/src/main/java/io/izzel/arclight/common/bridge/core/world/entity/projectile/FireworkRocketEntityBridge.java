/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import net.minecraft.world.item.ItemStack;

public interface FireworkRocketEntityBridge {

    default ItemStack bridge$getFireworkItem() {
        throw new AssertionError();
    }

    default void bridge$setFireworkItem(ItemStack item) {
        throw new AssertionError();
    }

    default java.util.UUID bridge$getSpawningEntity() {
        return null;
    }

    default void bridge$setSpawningEntity(java.util.UUID spawningEntity) {
    }
}
