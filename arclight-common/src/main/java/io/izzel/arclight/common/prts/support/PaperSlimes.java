/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.SlimeBridge;
import org.bukkit.craftbukkit.v.entity.CraftSlime;

public final class PaperSlimes {

    private PaperSlimes() {
    }

    public static boolean canWander(CraftSlime slime) {
        return ((SlimeBridge) slime.getHandle()).bridge$canWander();
    }

    public static void setWander(CraftSlime slime, boolean canWander) {
        ((SlimeBridge) slime.getHandle()).bridge$setWander(canWander);
    }
}
