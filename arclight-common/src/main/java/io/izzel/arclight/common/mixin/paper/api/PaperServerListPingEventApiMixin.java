/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.server.ServerListPingEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.server.ServerListPingEvent.class, remap = false)
public abstract class PaperServerListPingEventApiMixin {

    public net.kyori.adventure.text.Component motd() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void motd(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
