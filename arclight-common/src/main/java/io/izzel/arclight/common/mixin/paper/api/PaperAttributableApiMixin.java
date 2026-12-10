/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.attribute.Attributable.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.attribute.Attributable.class, remap = false)
public interface PaperAttributableApiMixin {

    public default void registerAttribute(org.bukkit.attribute.Attribute arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
