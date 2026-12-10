/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.util.CachedServerIcon.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.util.CachedServerIcon.class, remap = false)
public interface PaperCachedServerIconApiMixin {

    public default java.lang.String getData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
