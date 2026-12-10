/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.chat;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
class ViewerUnawareImpl implements io.papermc.paper.chat.ChatRenderer, io.papermc.paper.chat.ChatRenderer.ViewerUnaware {

    ViewerUnawareImpl(io.papermc.paper.chat.ChatRenderer.ViewerUnaware arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component render(org.bukkit.entity.Player arg0, net.kyori.adventure.text.Component arg1, net.kyori.adventure.text.Component arg2, net.kyori.adventure.audience.Audience arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component render(org.bukkit.entity.Player arg0, net.kyori.adventure.text.Component arg1, net.kyori.adventure.text.Component arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static final class Default extends io.papermc.paper.chat.ViewerUnawareImpl implements io.papermc.paper.chat.ChatRenderer.Default {

        Default(io.papermc.paper.chat.ChatRenderer.ViewerUnaware arg0) {
            super((io.papermc.paper.chat.ChatRenderer.ViewerUnaware) null);
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
