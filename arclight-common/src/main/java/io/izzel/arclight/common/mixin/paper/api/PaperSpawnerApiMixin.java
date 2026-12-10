/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.spawner.Spawner.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.spawner.Spawner.class, remap = false)
public interface PaperSpawnerApiMixin {

    public default boolean isActivated() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetTimer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSpawnedItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
