/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftRavager;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftRavager.class, remap = false)
public abstract class Paperentity_CraftRavagerMixin {

    private CraftRavager self() {
        return (CraftRavager) (Object) this;
    }

    public int getAttackTicks() {
        return PaperMobHelpers.Ravagers.getAttackTicks(this.self());
    }

    public int getRoarTicks() {
        return PaperMobHelpers.Ravagers.getRoarTicks(this.self());
    }

    public int getStunnedTicks() {
        return PaperMobHelpers.Ravagers.getStunnedTicks(this.self());
    }

    public void setAttackTicks(int arg0) {
        PaperMobHelpers.Ravagers.setAttackTicks(this.self(), arg0);
    }

    public void setRoarTicks(int arg0) {
        PaperMobHelpers.Ravagers.setRoarTicks(this.self(), arg0);
    }

    public void setStunnedTicks(int arg0) {
        PaperMobHelpers.Ravagers.setStunnedTicks(this.self(), arg0);
    }
}
