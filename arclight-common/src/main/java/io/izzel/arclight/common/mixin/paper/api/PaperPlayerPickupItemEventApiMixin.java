/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerPickupItemEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerPickupItemEvent.class, remap = false)
public abstract class PaperPlayerPickupItemEventApiMixin {

    public void setFlyAtPlayer(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean getFlyAtPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
