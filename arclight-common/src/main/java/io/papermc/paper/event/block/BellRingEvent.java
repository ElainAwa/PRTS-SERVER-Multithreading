/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BellRingEvent extends org.bukkit.event.block.BellRingEvent {

    public BellRingEvent(org.bukkit.block.Block arg0, org.bukkit.block.BlockFace arg1, org.bukkit.entity.Entity arg2) {
        super((org.bukkit.block.Block) null, (org.bukkit.block.BlockFace) null, (org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
