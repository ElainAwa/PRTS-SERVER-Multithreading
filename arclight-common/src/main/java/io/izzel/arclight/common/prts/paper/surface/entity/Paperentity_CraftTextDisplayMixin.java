/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftTextDisplay;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTextDisplay.class, remap = false)
public abstract class Paperentity_CraftTextDisplayMixin {

    private CraftTextDisplay self() {
        return (CraftTextDisplay) (Object) this;
    }

    public net.kyori.adventure.text.Component text() {
        return PaperEntityMiscHelpers.TextDisplays.text(this.self());
    }

    public void text(net.kyori.adventure.text.Component arg0) {
        PaperEntityMiscHelpers.TextDisplays.text(this.self(), arg0);
    }
}
