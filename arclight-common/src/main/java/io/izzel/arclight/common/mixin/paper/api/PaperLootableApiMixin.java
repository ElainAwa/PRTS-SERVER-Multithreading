/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.loot.Lootable.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.loot.Lootable.class, remap = false)
public interface PaperLootableApiMixin {

    public default void setLootTable(org.bukkit.loot.LootTable arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasLootTable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void clearLootTable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
