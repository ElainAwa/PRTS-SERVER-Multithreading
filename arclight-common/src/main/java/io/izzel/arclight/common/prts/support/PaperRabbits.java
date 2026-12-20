/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.RabbitBridge;
import org.bukkit.craftbukkit.v.entity.CraftRabbit;

public final class PaperRabbits {

    private PaperRabbits() {
    }

    public static int getMoreCarrotTicks(CraftRabbit rabbit) {
        return ((RabbitBridge) rabbit.getHandle()).bridge$getMoreCarrotTicks();
    }

    public static void setMoreCarrotTicks(CraftRabbit rabbit, int ticks) {
        ((RabbitBridge) rabbit.getHandle()).bridge$setMoreCarrotTicks(ticks);
    }
}
