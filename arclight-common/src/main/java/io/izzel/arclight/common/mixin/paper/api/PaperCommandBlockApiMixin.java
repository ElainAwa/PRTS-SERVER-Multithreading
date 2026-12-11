/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.CommandBlock.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.CommandBlock.class, remap = false)
public interface PaperCommandBlockApiMixin {

    public default net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void name(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
