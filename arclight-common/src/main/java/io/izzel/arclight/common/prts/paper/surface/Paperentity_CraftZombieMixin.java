/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftZombie.class, remap = false)
public abstract class Paperentity_CraftZombieMixin {

    public boolean isArmsRaised() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isDrowning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setArmsRaised(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void startDrowning(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void stopDrowning() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean supportsBreakingDoors() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
