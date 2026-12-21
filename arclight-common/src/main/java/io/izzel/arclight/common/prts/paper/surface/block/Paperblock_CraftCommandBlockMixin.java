/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftCommandBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCommandBlock.class, remap = false)
public abstract class Paperblock_CraftCommandBlockMixin {

    private CraftCommandBlock self() {
        return (CraftCommandBlock) (Object) this;
    }

    public net.kyori.adventure.text.Component name() {
        return PaperNamedBlocks.commandName(this.self());
    }

    public void name(net.kyori.adventure.text.Component arg0) {
        PaperNamedBlocks.commandName(this.self(), arg0);
    }
}
