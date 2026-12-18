/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTextDisplay.class, remap = false)
public abstract class Paperentity_CraftTextDisplayMixin {

    public net.kyori.adventure.text.Component text() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void text(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
