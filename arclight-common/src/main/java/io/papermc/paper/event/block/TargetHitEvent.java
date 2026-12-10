/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TargetHitEvent extends org.bukkit.event.entity.ProjectileHitEvent {

    public TargetHitEvent(org.bukkit.entity.Projectile arg0, org.bukkit.block.Block arg1, org.bukkit.block.BlockFace arg2, int arg3) {
        super((org.bukkit.entity.Projectile) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getSignalStrength() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSignalStrength(int arg0) {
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
