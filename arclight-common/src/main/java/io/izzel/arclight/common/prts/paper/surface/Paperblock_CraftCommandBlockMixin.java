/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCommandBlock.class, remap = false)
public abstract class Paperblock_CraftCommandBlockMixin {

    public net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void name(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
