/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftBee;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBee.class, remap = false)
public abstract class Paperentity_CraftBeeMixin {

    private CraftBee self() {
        return (CraftBee) (Object) this;
    }

    public int getCropsGrownSincePollination() {
        return PaperMobHelpers.Bees.getCropsGrownSincePollination(this.self());
    }

    public net.kyori.adventure.util.TriState getRollingOverride() {
        return PaperMobHelpers.Bees.getRollingOverride(this.self());
    }

    public int getTicksSincePollination() {
        return PaperMobHelpers.Bees.getTicksSincePollination(this.self());
    }

    public boolean isRolling() {
        return PaperMobHelpers.Bees.isRolling(this.self());
    }

    public void setCropsGrownSincePollination(int arg0) {
        PaperMobHelpers.Bees.setCropsGrownSincePollination(this.self(), arg0);
    }

    public void setRollingOverride(net.kyori.adventure.util.TriState arg0) {
        PaperMobHelpers.Bees.setRollingOverride(this.self(), arg0);
    }

    public void setTicksSincePollination(int arg0) {
        PaperMobHelpers.Bees.setTicksSincePollination(this.self(), arg0);
    }
}
