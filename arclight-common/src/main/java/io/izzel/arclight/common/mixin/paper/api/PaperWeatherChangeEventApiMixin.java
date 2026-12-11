/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.weather.WeatherChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.weather.WeatherChangeEvent.class, remap = false)
public abstract class PaperWeatherChangeEventApiMixin {

    public org.bukkit.event.weather.WeatherChangeEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
