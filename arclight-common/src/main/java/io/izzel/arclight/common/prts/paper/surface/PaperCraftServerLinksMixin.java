/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftServerLinks.class, remap = false)
public abstract class PaperCraftServerLinksMixin {

    public org.bukkit.ServerLinks.ServerLink addLink(net.kyori.adventure.text.Component arg0, java.net.URI arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
