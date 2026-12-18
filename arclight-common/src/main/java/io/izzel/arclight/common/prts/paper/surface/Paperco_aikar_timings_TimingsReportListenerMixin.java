/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = co.aikar.timings.TimingsReportListener.class, remap = false)
public abstract class Paperco_aikar_timings_TimingsReportListenerMixin {

    public net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
