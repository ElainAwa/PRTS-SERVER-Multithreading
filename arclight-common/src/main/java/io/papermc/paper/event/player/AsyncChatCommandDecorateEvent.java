/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class AsyncChatCommandDecorateEvent extends io.papermc.paper.event.player.AsyncChatDecorateEvent {

    public AsyncChatCommandDecorateEvent(org.bukkit.entity.Player arg0, net.kyori.adventure.text.Component arg1) {
        super((org.bukkit.entity.Player) null, (net.kyori.adventure.text.Component) null);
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
