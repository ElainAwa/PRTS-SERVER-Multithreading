/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftEnchantingTable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftEnchantingTable.class, remap = false)
public abstract class Paperblock_CraftEnchantingTableMixin {

    private CraftEnchantingTable self() {
        return (CraftEnchantingTable) (Object) this;
    }

    public net.kyori.adventure.text.Component customName() {
        return PaperNamedBlocks.enchantingName(this.self());
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        PaperNamedBlocks.enchantingName(this.self(), arg0);
    }
}
