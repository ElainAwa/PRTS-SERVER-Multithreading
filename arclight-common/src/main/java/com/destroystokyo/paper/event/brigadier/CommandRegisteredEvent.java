/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class CommandRegisteredEvent<S extends com.destroystokyo.paper.brigadier.BukkitBrigadierCommandSource> extends org.bukkit.event.server.ServerEvent implements org.bukkit.event.Cancellable {

    public CommandRegisteredEvent(java.lang.String arg0, com.destroystokyo.paper.brigadier.BukkitBrigadierCommand<S> arg1, org.bukkit.command.Command arg2, com.mojang.brigadier.tree.RootCommandNode<S> arg3, com.mojang.brigadier.tree.LiteralCommandNode<S> arg4, com.mojang.brigadier.tree.ArgumentCommandNode<S, java.lang.String> arg5) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getCommandLabel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.brigadier.BukkitBrigadierCommand<S> getBrigadierCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.Command getCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.tree.RootCommandNode<S> getRoot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.tree.ArgumentCommandNode<S, java.lang.String> getDefaultArgs() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.mojang.brigadier.tree.LiteralCommandNode<S> getLiteral() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLiteral(com.mojang.brigadier.tree.LiteralCommandNode<S> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRawCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRawCommand(boolean arg0) {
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
