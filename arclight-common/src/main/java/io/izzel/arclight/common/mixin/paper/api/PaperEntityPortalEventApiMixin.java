/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityPortalEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityPortalEvent.class, remap = false)
public abstract class PaperEntityPortalEventApiMixin {

    public org.bukkit.PortalType getPortalType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getTo() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setTo(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
