/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperZombies;
import org.bukkit.craftbukkit.v.entity.CraftZombie;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftZombie.class, remap = false)
public abstract class Paperentity_CraftZombieMixin {

    private CraftZombie self() {
        return (CraftZombie) (Object) this;
    }

    public boolean isArmsRaised() {
        return PaperZombies.isArmsRaised(this.self());
    }

    public boolean isDrowning() {
        return PaperZombies.isDrowning(this.self());
    }

    public void setArmsRaised(boolean arg0) {
        PaperZombies.setArmsRaised(this.self(), arg0);
    }

    public void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldBurnInDay() {
        return PaperZombies.shouldBurnInDay(this.self());
    }

    public void startDrowning(int arg0) {
        PaperZombies.startDrowning(this.self(), arg0);
    }

    public void stopDrowning() {
        PaperZombies.stopDrowning(this.self());
    }

    public boolean supportsBreakingDoors() {
        return PaperZombies.supportsBreakingDoors(this.self());
    }
}
