/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.ExperienceOrb.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.ExperienceOrb.class, remap = false)
public interface PaperExperienceOrbApiMixin {

    public default int getCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCount(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isFromBottle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.UUID getTriggerEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.UUID getSourceEntityId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.ExperienceOrb.SpawnReason getSpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
