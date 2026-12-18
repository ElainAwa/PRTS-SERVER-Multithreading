/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftExperienceOrb.class, remap = false)
public abstract class Paperentity_CraftExperienceOrbMixin {

    public int getCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getSourceEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.ExperienceOrb.SpawnReason getSpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getTriggerEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCount(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
