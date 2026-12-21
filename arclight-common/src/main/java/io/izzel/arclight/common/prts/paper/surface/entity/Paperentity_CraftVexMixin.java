/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftVex;
import org.bukkit.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVex.class, remap = false)
public abstract class Paperentity_CraftVexMixin {

    private CraftVex self() {
        return (CraftVex) (Object) this;
    }

    public int getLimitedLifetimeTicks() {
        return PaperMobHelpers.Vexes.getLimitedLifetimeTicks(this.self());
    }

    public Mob getSummoner() {
        return PaperMobHelpers.Vexes.getSummoner(this.self());
    }

    public boolean hasLimitedLifetime() {
        return PaperMobHelpers.Vexes.hasLimitedLifetime(this.self());
    }

    public void setLimitedLifetime(boolean arg0) {
        PaperMobHelpers.Vexes.setLimitedLifetime(this.self(), arg0);
    }

    public void setLimitedLifetimeTicks(int arg0) {
        PaperMobHelpers.Vexes.setLimitedLifetimeTicks(this.self(), arg0);
    }

    public void setSummoner(Mob arg0) {
        PaperMobHelpers.Vexes.setSummoner(this.self(), arg0);
    }
}
