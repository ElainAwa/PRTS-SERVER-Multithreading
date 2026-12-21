/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperExperienceOrbs;
import org.bukkit.craftbukkit.v.entity.CraftExperienceOrb;
import org.bukkit.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftExperienceOrb.class, remap = false)
public abstract class Paperentity_CraftExperienceOrbMixin {

    private CraftExperienceOrb self() {
        return (CraftExperienceOrb) (Object) this;
    }

    public int getCount() {
        return PaperExperienceOrbs.getCount(this.self());
    }

    public java.util.UUID getSourceEntityId() {
        return PaperExperienceOrbs.getSourceEntityId(this.self());
    }

    public ExperienceOrb.SpawnReason getSpawnReason() {
        return PaperExperienceOrbs.getSpawnReason(this.self());
    }

    public java.util.UUID getTriggerEntityId() {
        return PaperExperienceOrbs.getTriggerEntityId(this.self());
    }

    public void setCount(int arg0) {
        PaperExperienceOrbs.setCount(this.self(), arg0);
    }
}
