/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityDismountEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityDismountEvent.class, remap = false)
public abstract class PaperEntityDismountEventApiMixin {

    public boolean isCancellable() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
