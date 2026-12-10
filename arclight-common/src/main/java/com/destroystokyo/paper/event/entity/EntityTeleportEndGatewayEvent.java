/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityTeleportEndGatewayEvent extends org.bukkit.event.entity.EntityTeleportEvent {

    public EntityTeleportEndGatewayEvent(org.bukkit.entity.Entity arg0, org.bukkit.Location arg1, org.bukkit.Location arg2, org.bukkit.block.EndGateway arg3) {
        super((org.bukkit.entity.Entity) null, (org.bukkit.Location) null, (org.bukkit.Location) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.EndGateway getGateway() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
