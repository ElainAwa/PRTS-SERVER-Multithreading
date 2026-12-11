/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerBedFailEnterEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerBedFailEnterEvent(org.bukkit.entity.Player arg0, io.papermc.paper.event.player.PlayerBedFailEnterEvent.FailReason arg1, org.bukkit.block.Block arg2, boolean arg3, net.kyori.adventure.text.Component arg4) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.player.PlayerBedFailEnterEvent.FailReason getFailReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getBed() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean getWillExplode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWillExplode(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component getMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setMessage(net.kyori.adventure.text.Component arg0) {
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

    public enum FailReason {
        NOT_POSSIBLE_HERE,
        NOT_POSSIBLE_NOW,
        TOO_FAR_AWAY,
        OBSTRUCTED,
        OTHER_PROBLEM,
        NOT_SAFE;

    }
}
