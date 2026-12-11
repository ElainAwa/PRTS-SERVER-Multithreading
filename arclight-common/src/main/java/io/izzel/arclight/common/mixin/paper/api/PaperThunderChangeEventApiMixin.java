/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.weather.ThunderChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.weather.ThunderChangeEvent.class, remap = false)
public abstract class PaperThunderChangeEventApiMixin {

    public org.bukkit.event.weather.ThunderChangeEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
