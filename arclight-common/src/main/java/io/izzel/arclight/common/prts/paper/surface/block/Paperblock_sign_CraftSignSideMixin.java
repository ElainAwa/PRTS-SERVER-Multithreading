/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperSigns;
import org.bukkit.craftbukkit.v.block.sign.CraftSignSide;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.sign.CraftSignSide.class, remap = false)
public abstract class Paperblock_sign_CraftSignSideMixin {

    private CraftSignSide self() {
        return (CraftSignSide) (Object) this;
    }

    public net.kyori.adventure.text.Component line(int arg0) {
        return PaperSigns.line(this.self(), arg0);
    }

    public void line(int arg0, net.kyori.adventure.text.Component arg1) {
        PaperSigns.line(this.self(), arg0, arg1);
    }

    public java.util.List lines() {
        return PaperSigns.lines(this.self());
    }
}
