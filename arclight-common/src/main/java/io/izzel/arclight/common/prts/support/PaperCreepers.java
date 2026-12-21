/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.CreeperIgniteBridge;
import org.bukkit.craftbukkit.v.entity.CraftCreeper;

public final class PaperCreepers {

    private PaperCreepers() {
    }

    public static boolean isIgnited(CraftCreeper creeper) {
        return creeper.getHandle().isIgnited();
    }

    public static void setIgnited(CraftCreeper creeper, boolean ignited) {
        ((CreeperIgniteBridge) creeper.getHandle()).bridge$setIgnited(ignited);
    }
}
