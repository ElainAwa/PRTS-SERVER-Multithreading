/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Keyed.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Keyed.class, remap = false)
public interface PaperKeyedApiMixin {

    public default net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
