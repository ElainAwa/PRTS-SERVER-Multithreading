/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.server.TabCompleteEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.server.TabCompleteEvent.class, remap = false)
public abstract class PaperTabCompleteEventApiMixin {

    public boolean isCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getLocation() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
