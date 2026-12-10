/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerLoginEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerLoginEvent.class, remap = false)
public abstract class PaperPlayerLoginEventApiMixin {

    public net.kyori.adventure.text.Component kickMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void kickMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void disallow(
            org.bukkit.event.player.PlayerLoginEvent.Result arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
