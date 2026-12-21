/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperVillagers;
import org.bukkit.craftbukkit.v.entity.CraftVillager;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVillager.class, remap = false)
public abstract class Paperentity_CraftVillagerMixin {

    private CraftVillager self() {
        return (CraftVillager) (Object) this;
    }

    public boolean addTrades(int arg0) {
        return PaperVillagers.addTrades(this.self(), arg0);
    }

    public void clearReputations() {
        PaperVillagers.clearReputations(this.self());
    }

    public com.destroystokyo.paper.entity.villager.Reputation getReputation(java.util.UUID arg0) {
        return PaperVillagers.getReputation(this.self(), arg0);
    }

    public java.util.Map getReputations() {
        return PaperVillagers.getReputations(this.self());
    }

    public int getRestocksToday() {
        return PaperVillagers.getRestocksToday(this.self());
    }

    public boolean increaseLevel(int arg0) {
        return PaperVillagers.increaseLevel(this.self(), arg0);
    }

    public void setReputation(java.util.UUID arg0, com.destroystokyo.paper.entity.villager.Reputation arg1) {
        PaperVillagers.setReputation(this.self(), arg0, arg1);
    }

    public void setReputations(java.util.Map arg0) {
        PaperVillagers.setReputations(this.self(), arg0);
    }

    public void setRestocksToday(int arg0) {
        PaperVillagers.setRestocksToday(this.self(), arg0);
    }
}
