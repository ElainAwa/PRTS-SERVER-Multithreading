/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class AsyncPlayerSendSuggestionsEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public AsyncPlayerSendSuggestionsEvent(org.bukkit.entity.Player arg0, com.mojang.brigadier.suggestion.Suggestions arg1, java.lang.String arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getBuffer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.suggestion.Suggestions getSuggestions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSuggestions(com.mojang.brigadier.suggestion.Suggestions arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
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
