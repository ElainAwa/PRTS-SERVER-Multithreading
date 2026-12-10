/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerNameEntityEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerNameEntityEvent(org.bukkit.entity.Player arg0, org.bukkit.entity.LivingEntity arg1, net.kyori.adventure.text.Component arg2, boolean arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component getName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEntity(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isPersistent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPersistent(boolean arg0) {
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
