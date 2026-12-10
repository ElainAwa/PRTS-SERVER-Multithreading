/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerLocaleChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerLocaleChangeEvent.class, remap = false)
public abstract class PaperPlayerLocaleChangeEventApiMixin {

    public java.util.Locale locale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
