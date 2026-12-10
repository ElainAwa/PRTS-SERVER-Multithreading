/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerFailMoveEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerFailMoveEvent(org.bukkit.entity.Player arg0, io.papermc.paper.event.player.PlayerFailMoveEvent.FailReason arg1, boolean arg2, boolean arg3, org.bukkit.Location arg4, org.bukkit.Location arg5) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.player.PlayerFailMoveEvent.FailReason getFailReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getFrom() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getTo() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isAllowed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setAllowed(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean getLogWarning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLogWarning(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }

    public enum FailReason {
        MOVED_INTO_UNLOADED_CHUNK,
        MOVED_TOO_QUICKLY,
        MOVED_WRONGLY,
        CLIPPED_INTO_BLOCK;

    }
}
