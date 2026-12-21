/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperAdventure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.CraftServerLinks.CraftServerLink.class, remap = false)
public abstract class PaperCraftServerLinks_CraftServerLinkMixin {

    @Shadow
    public abstract String getDisplayName();

    public net.kyori.adventure.text.Component displayName() {
        return PaperAdventure.readText(this.getDisplayName());
    }
}
