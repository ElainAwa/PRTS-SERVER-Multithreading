/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperAdventure;
import org.bukkit.craftbukkit.v.CraftServerLinks;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftServerLinks.class, remap = false)
public abstract class PaperCraftServerLinksMixin {

    public org.bukkit.ServerLinks.ServerLink addLink(net.kyori.adventure.text.Component arg0, java.net.URI arg1) {
        return ((CraftServerLinks) (Object) this).addLink(PaperAdventure.writeText(arg0), arg1);
    }
}
