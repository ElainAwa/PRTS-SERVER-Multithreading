/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.TextDisplay.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.TextDisplay.class, remap = false)
public interface PaperTextDisplayApiMixin {

    public default net.kyori.adventure.text.Component text() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void text(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
