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

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
