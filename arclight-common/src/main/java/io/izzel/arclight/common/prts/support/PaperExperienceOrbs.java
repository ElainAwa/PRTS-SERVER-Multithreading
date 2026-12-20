/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.ExperienceOrbBridge;
import org.bukkit.craftbukkit.v.entity.CraftExperienceOrb;

public final class PaperExperienceOrbs {

    private PaperExperienceOrbs() {
    }

    public static int getCount(CraftExperienceOrb orb) {
        return ((ExperienceOrbBridge) orb.getHandle()).bridge$getCount();
    }

    public static void setCount(CraftExperienceOrb orb, int count) {
        ((ExperienceOrbBridge) orb.getHandle()).bridge$setCount(count);
    }

    public static java.util.UUID getSourceEntityId(CraftExperienceOrb orb) {
        return ((ExperienceOrbBridge) orb.getHandle()).bridge$getSourceEntityId();
    }

    public static java.util.UUID getTriggerEntityId(CraftExperienceOrb orb) {
        return ((ExperienceOrbBridge) orb.getHandle()).bridge$getTriggerEntityId();
    }

    public static org.bukkit.entity.ExperienceOrb.SpawnReason getSpawnReason(CraftExperienceOrb orb) {
        return ((ExperienceOrbBridge) orb.getHandle()).bridge$getSpawnReason();
    }
}
