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
}
