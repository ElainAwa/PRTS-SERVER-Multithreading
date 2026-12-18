/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftContainer.class, remap = false)
public abstract class Paperblock_CraftContainerMixin {

    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
