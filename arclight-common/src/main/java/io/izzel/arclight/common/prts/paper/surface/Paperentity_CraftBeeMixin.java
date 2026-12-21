/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperBees;
import org.bukkit.craftbukkit.v.entity.CraftBee;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftBee.class, remap = false)
public abstract class Paperentity_CraftBeeMixin {

    private CraftBee self() {
        return (CraftBee) (Object) this;
    }

    public int getCropsGrownSincePollination() {
        return PaperBees.getCropsGrownSincePollination(this.self());
    }

    public net.kyori.adventure.util.TriState getRollingOverride() {
        return PaperBees.getRollingOverride(this.self());
    }

    public int getTicksSincePollination() {
        return PaperBees.getTicksSincePollination(this.self());
    }

    public boolean isRolling() {
        return PaperBees.isRolling(this.self());
    }

    public void setCropsGrownSincePollination(int arg0) {
        PaperBees.setCropsGrownSincePollination(this.self(), arg0);
    }

    public void setRollingOverride(net.kyori.adventure.util.TriState arg0) {
        PaperBees.setRollingOverride(this.self(), arg0);
    }

    public void setTicksSincePollination(int arg0) {
        PaperBees.setTicksSincePollination(this.self(), arg0);
    }
}
