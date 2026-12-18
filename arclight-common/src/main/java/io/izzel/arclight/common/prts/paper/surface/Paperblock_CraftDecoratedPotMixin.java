/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftDecoratedPot.class, remap = false)
public abstract class Paperblock_CraftDecoratedPotMixin {

    public void setLootTable(org.bukkit.loot.LootTable arg0, long arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
