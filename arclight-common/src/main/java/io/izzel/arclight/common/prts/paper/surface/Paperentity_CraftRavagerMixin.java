/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperRavagers;
import org.bukkit.craftbukkit.v.entity.CraftRavager;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftRavager.class, remap = false)
public abstract class Paperentity_CraftRavagerMixin {

    private CraftRavager self() {
        return (CraftRavager) (Object) this;
    }

    public int getAttackTicks() {
        return PaperRavagers.getAttackTicks(this.self());
    }

    public int getRoarTicks() {
        return PaperRavagers.getRoarTicks(this.self());
    }

    public int getStunnedTicks() {
        return PaperRavagers.getStunnedTicks(this.self());
    }

    public void setAttackTicks(int arg0) {
        PaperRavagers.setAttackTicks(this.self(), arg0);
    }

    public void setRoarTicks(int arg0) {
        PaperRavagers.setRoarTicks(this.self(), arg0);
    }

    public void setStunnedTicks(int arg0) {
        PaperRavagers.setStunnedTicks(this.self(), arg0);
    }
}
