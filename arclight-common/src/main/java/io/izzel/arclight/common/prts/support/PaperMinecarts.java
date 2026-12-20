/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.bukkit.Material;
import org.bukkit.craftbukkit.v.CraftLootTable;
import org.bukkit.craftbukkit.v.entity.CraftMinecart;
import org.bukkit.craftbukkit.v.entity.CraftMinecartContainer;
import org.bukkit.craftbukkit.v.util.CraftMagicNumbers;
import org.bukkit.loot.LootTable;

public final class PaperMinecarts {

    private PaperMinecarts() {
    }

    public static Material getMinecartMaterial(CraftMinecart minecart) {
        return CraftMagicNumbers.getMaterial(minecart.getHandle().getPickResult().getItem());
    }

    public static void setLootTable(CraftMinecartContainer minecart, LootTable table, long seed) {
        minecart.getHandle().setLootTable(CraftLootTable.bukkitToMinecraft(table), seed);
    }
}
