/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperVexes;
import org.bukkit.craftbukkit.v.entity.CraftVex;
import org.bukkit.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftVex.class, remap = false)
public abstract class Paperentity_CraftVexMixin {

    private CraftVex self() {
        return (CraftVex) (Object) this;
    }

    public int getLimitedLifetimeTicks() {
        return PaperVexes.getLimitedLifetimeTicks(this.self());
    }

    public Mob getSummoner() {
        return PaperVexes.getSummoner(this.self());
    }

    public boolean hasLimitedLifetime() {
        return PaperVexes.hasLimitedLifetime(this.self());
    }

    public void setLimitedLifetime(boolean arg0) {
        PaperVexes.setLimitedLifetime(this.self(), arg0);
    }

    public void setLimitedLifetimeTicks(int arg0) {
        PaperVexes.setLimitedLifetimeTicks(this.self(), arg0);
    }

    public void setSummoner(Mob arg0) {
        PaperVexes.setSummoner(this.self(), arg0);
    }
}
