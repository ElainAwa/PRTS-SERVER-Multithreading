/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class AsyncPlayerSendCommandsEvent<S extends io.papermc.paper.command.brigadier.CommandSourceStack> extends org.bukkit.event.player.PlayerEvent {

    public AsyncPlayerSendCommandsEvent(org.bukkit.entity.Player arg0, com.mojang.brigadier.tree.RootCommandNode<S> arg1, boolean arg2) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.tree.RootCommandNode<S> getCommandNode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasFiredAsync() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
