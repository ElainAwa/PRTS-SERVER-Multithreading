/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVillager.class, remap = false)
public abstract class Paperentity_CraftVillagerMixin {

    public boolean addTrades(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void clearReputations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.entity.villager.Reputation getReputation(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Map getReputations() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getRestocksToday() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean increaseLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setReputation(java.util.UUID arg0, com.destroystokyo.paper.entity.villager.Reputation arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setReputations(java.util.Map arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRestocksToday(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
