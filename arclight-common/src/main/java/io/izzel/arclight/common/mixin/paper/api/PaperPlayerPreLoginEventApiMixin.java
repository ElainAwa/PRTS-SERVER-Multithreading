/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerPreLoginEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerPreLoginEvent.class, remap = false)
public abstract class PaperPlayerPreLoginEventApiMixin {

    public net.kyori.adventure.text.Component kickMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kickMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void disallow(
            org.bukkit.event.player.PlayerPreLoginEvent.Result arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
