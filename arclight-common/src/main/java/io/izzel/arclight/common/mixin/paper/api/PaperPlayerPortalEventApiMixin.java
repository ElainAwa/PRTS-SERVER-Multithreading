/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerPortalEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerPortalEvent.class, remap = false)
public abstract class PaperPlayerPortalEventApiMixin {

    public org.bukkit.Location getTo() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTo(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willDismountPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<io.papermc.paper.entity.TeleportFlag.Relative> getRelativeTeleportationFlags() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
