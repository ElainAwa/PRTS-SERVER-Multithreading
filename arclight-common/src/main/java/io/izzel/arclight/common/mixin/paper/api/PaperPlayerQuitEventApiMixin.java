/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerQuitEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerQuitEvent.class, remap = false)
public abstract class PaperPlayerQuitEventApiMixin {

    public net.kyori.adventure.text.Component quitMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void quitMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.player.PlayerQuitEvent.QuitReason getReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
