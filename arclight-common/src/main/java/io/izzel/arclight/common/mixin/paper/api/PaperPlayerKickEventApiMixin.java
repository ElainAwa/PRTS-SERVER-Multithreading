/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerKickEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerKickEvent.class, remap = false)
public abstract class PaperPlayerKickEventApiMixin {

    public net.kyori.adventure.text.Component leaveMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void leaveMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component reason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void reason(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.player.PlayerKickEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
