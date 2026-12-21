/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftDecoratedPot;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftDecoratedPot.class, remap = false)
public abstract class Paperblock_CraftDecoratedPotMixin {

    private CraftDecoratedPot self() {
        return (CraftDecoratedPot) (Object) this;
    }

    public void setLootTable(org.bukkit.loot.LootTable arg0, long arg1) {
        PaperNamedBlocks.setPotLootTable(this.self(), arg0, arg1);
    }
}
