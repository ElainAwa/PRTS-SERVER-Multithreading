/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftSign.class, remap = false)
public abstract class Paperblock_CraftSignMixin {

    public java.util.UUID getAllowedEditorUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.sign.Side getInteractableSideFor(double arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component line(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void line(int arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List lines() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAllowedEditorUniqueId(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
