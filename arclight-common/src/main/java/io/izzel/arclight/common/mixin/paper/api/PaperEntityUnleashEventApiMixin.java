/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityUnleashEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityUnleashEvent.class, remap = false)
public abstract class PaperEntityUnleashEventApiMixin {

    public boolean isDropLeash() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDropLeash(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
