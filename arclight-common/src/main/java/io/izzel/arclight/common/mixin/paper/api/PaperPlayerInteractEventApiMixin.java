/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerInteractEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerInteractEvent.class, remap = false)
public abstract class PaperPlayerInteractEventApiMixin {

    public org.bukkit.Location getInteractionPoint() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
