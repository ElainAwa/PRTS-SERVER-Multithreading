/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityCompostItemEvent extends io.papermc.paper.event.block.CompostItemEvent implements org.bukkit.event.Cancellable {

    public EntityCompostItemEvent(org.bukkit.entity.Entity arg0, org.bukkit.block.Block arg1, org.bukkit.inventory.ItemStack arg2, boolean arg3) {
        super((org.bukkit.block.Block) null, (org.bukkit.inventory.ItemStack) null, false);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
