/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerGameModeChangeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerGameModeChangeEvent.class, remap = false)
public abstract class PaperPlayerGameModeChangeEventApiMixin {

    public org.bukkit.event.player.PlayerGameModeChangeEvent.Cause getCause() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component cancelMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void cancelMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
