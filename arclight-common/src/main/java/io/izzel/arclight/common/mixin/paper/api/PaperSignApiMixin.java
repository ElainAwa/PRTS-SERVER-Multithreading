/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.Sign.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.Sign.class, remap = false)
public interface PaperSignApiMixin {

    public default java.util.List<net.kyori.adventure.text.Component> lines() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component line(int arg0) throws java.lang.IndexOutOfBoundsException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void line(
            int arg0, net.kyori.adventure.text.Component arg1) throws java.lang.IndexOutOfBoundsException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.UUID getAllowedEditorUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAllowedEditorUniqueId(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.sign.Side getInteractableSideFor(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.sign.Side getInteractableSideFor(io.papermc.paper.math.Position arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.sign.Side getInteractableSideFor(double arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
