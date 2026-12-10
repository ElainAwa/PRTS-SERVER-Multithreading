/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerChangeBeaconEffectEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {

    public PlayerChangeBeaconEffectEvent(org.bukkit.entity.Player arg0, org.bukkit.potion.PotionEffectType arg1, org.bukkit.potion.PotionEffectType arg2, org.bukkit.block.Block arg3) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffectType getPrimary() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPrimary(org.bukkit.potion.PotionEffectType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.potion.PotionEffectType getSecondary() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSecondary(org.bukkit.potion.PotionEffectType arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Block getBeacon() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willConsumeItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setConsumeItem(boolean arg0) {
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
