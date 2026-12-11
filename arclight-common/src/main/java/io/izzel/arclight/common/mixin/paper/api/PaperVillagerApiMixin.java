/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Villager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Villager.class, remap = false)
public interface PaperVillagerApiMixin {

    public default boolean increaseLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean addTrades(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getRestocksToday() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRestocksToday(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default com.destroystokyo.paper.entity.villager.Reputation getReputation(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Map<java.util.UUID, com.destroystokyo.paper.entity.villager.Reputation> getReputations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setReputation(java.util.UUID arg0, com.destroystokyo.paper.entity.villager.Reputation arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setReputations(
            java.util.Map<java.util.UUID, com.destroystokyo.paper.entity.villager.Reputation> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void clearReputations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
