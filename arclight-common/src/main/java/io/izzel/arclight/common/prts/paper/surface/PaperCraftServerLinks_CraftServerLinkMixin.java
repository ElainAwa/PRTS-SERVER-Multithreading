/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.CraftServerLinks$CraftServerLink.class, remap = false)
public abstract class PaperCraftServerLinks_CraftServerLinkMixin {

    public net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
