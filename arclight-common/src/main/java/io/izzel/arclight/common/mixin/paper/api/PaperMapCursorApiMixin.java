/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.map.MapCursor.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.map.MapCursor.class, remap = false)
public abstract class PaperMapCursorApiMixin {

    public net.kyori.adventure.text.Component caption() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void caption(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
