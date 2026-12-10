/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WorldGameRuleChangeEvent extends org.bukkit.event.world.WorldEvent implements org.bukkit.event.Cancellable {

    public WorldGameRuleChangeEvent(org.bukkit.World arg0, org.bukkit.command.CommandSender arg1, org.bukkit.GameRule<?> arg2, java.lang.String arg3) {
        super((org.bukkit.World) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.CommandSender getCommandSender() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.GameRule<?> getGameRule() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getValue() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setValue(java.lang.String arg0) {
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
