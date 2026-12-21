/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftExperienceOrb;
import org.bukkit.entity.ExperienceOrb;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftExperienceOrb.class, remap = false)
public abstract class Paperentity_CraftExperienceOrbMixin {

    private CraftExperienceOrb self() {
        return (CraftExperienceOrb) (Object) this;
    }

    public int getCount() {
        return PaperEntityMiscHelpers.ExperienceOrbs.getCount(this.self());
    }

    public java.util.UUID getSourceEntityId() {
        return PaperEntityMiscHelpers.ExperienceOrbs.getSourceEntityId(this.self());
    }

    public ExperienceOrb.SpawnReason getSpawnReason() {
        return PaperEntityMiscHelpers.ExperienceOrbs.getSpawnReason(this.self());
    }

    public java.util.UUID getTriggerEntityId() {
        return PaperEntityMiscHelpers.ExperienceOrbs.getTriggerEntityId(this.self());
    }

    public void setCount(int arg0) {
        PaperEntityMiscHelpers.ExperienceOrbs.setCount(this.self(), arg0);
    }
}
