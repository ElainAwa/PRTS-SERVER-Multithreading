/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerResourcePackStatusEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerResourcePackStatusEvent.class, remap = false)
public abstract class PaperPlayerResourcePackStatusEventApiMixin {

    public java.lang.String getHash() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
