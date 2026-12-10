/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.command.ProxiedCommandSender.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.command.ProxiedCommandSender.class, remap = false)
public interface PaperProxiedCommandSenderApiMixin {

    public default void sendMessage(
            net.kyori.adventure.identity.Identity arg0, net.kyori.adventure.text.Component arg1, net.kyori.adventure.audience.MessageType arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.audience.Audience audience() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
