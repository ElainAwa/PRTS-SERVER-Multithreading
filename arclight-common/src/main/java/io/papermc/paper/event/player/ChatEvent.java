/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class ChatEvent extends io.papermc.paper.event.player.AbstractChatEvent {

    public ChatEvent(org.bukkit.entity.Player arg0, java.util.Set<net.kyori.adventure.audience.Audience> arg1, io.papermc.paper.chat.ChatRenderer arg2, net.kyori.adventure.text.Component arg3, net.kyori.adventure.text.Component arg4, net.kyori.adventure.chat.SignedMessage arg5) {
        super(false, (org.bukkit.entity.Player) null, (java.util.Set) null, (io.papermc.paper.chat.ChatRenderer) null, (net.kyori.adventure.text.Component) null, (net.kyori.adventure.text.Component) null, (net.kyori.adventure.chat.SignedMessage) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }
}
