/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Tameable.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Tameable.class, remap = false)
public interface PaperTameableApiMixin {

    public default java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
