/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityPortalEnterEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityPortalEnterEvent.class, remap = false)
public abstract class PaperEntityPortalEnterEventApiMixin {

    public org.bukkit.PortalType getPortalType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
