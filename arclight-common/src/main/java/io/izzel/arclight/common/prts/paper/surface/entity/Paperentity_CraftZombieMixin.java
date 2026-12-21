/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftZombie;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftZombie.class, remap = false)
public abstract class Paperentity_CraftZombieMixin {

    private CraftZombie self() {
        return (CraftZombie) (Object) this;
    }

    public boolean isArmsRaised() {
        return PaperMobHelpers.Zombies.isArmsRaised(this.self());
    }

    public boolean isDrowning() {
        return PaperMobHelpers.Zombies.isDrowning(this.self());
    }

    public void setArmsRaised(boolean arg0) {
        PaperMobHelpers.Zombies.setArmsRaised(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        PaperMobHelpers.Zombies.setShouldBurnInDay(this.self(), arg0);
    }

    public boolean shouldBurnInDay() {
        return PaperMobHelpers.Zombies.shouldBurnInDay(this.self());
    }

    public void startDrowning(int arg0) {
        PaperMobHelpers.Zombies.startDrowning(this.self(), arg0);
    }

    public void stopDrowning() {
        PaperMobHelpers.Zombies.stopDrowning(this.self());
    }

    public boolean supportsBreakingDoors() {
        return PaperMobHelpers.Zombies.supportsBreakingDoors(this.self());
    }
}
