/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperNamedBlocks;
import org.bukkit.craftbukkit.v.block.CraftContainer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftContainer.class, remap = false)
public abstract class Paperblock_CraftContainerMixin {

    private CraftContainer<?> self() {
        return (CraftContainer<?>) (Object) this;
    }

    public net.kyori.adventure.text.Component customName() {
        return PaperNamedBlocks.containerName(this.self());
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        PaperNamedBlocks.containerName(this.self(), arg0);
    }
}
