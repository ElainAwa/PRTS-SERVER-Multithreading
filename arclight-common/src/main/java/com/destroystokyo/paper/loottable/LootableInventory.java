/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.loottable;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface LootableInventory extends org.bukkit.loot.Lootable {

    public boolean isRefillEnabled();

    public boolean hasBeenFilled();

    public default boolean hasPlayerLooted(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canPlayerLoot(java.util.UUID arg0);

    public boolean hasPlayerLooted(java.util.UUID arg0);

    public default java.lang.Long getLastLooted(org.bukkit.entity.Player arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Long getLastLooted(java.util.UUID arg0);

    public default boolean setHasPlayerLooted(org.bukkit.entity.Player arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean setHasPlayerLooted(java.util.UUID arg0, boolean arg1);

    public boolean hasPendingRefill();

    public long getLastFilled();

    public long getNextRefill();

    public long setNextRefill(long arg0);
}
