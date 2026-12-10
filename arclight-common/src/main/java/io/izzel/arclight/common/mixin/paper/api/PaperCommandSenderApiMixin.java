/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.command.CommandSender.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.command.CommandSender.class, remap = false)
public interface PaperCommandSenderApiMixin {

    public default net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(
            net.kyori.adventure.identity.Identity arg0, net.kyori.adventure.text.Component arg1, net.kyori.adventure.audience.MessageType arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendRichMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendRichMessage(
            java.lang.String arg0, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendPlainMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(net.md_5.bungee.api.chat.BaseComponent arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendMessage(net.md_5.bungee.api.chat.BaseComponent... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
