/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.RavagerBridge;
import org.bukkit.craftbukkit.v.entity.CraftRavager;

public final class PaperRavagers {

    private PaperRavagers() {
    }

    public static int getAttackTicks(CraftRavager ravager) {
        return ravager.getHandle().getAttackTick();
    }

    public static void setAttackTicks(CraftRavager ravager, int ticks) {
        ((RavagerBridge) ravager.getHandle()).bridge$setAttackTick(ticks);
    }

    public static int getStunnedTicks(CraftRavager ravager) {
        return ravager.getHandle().getStunnedTick();
    }

    public static void setStunnedTicks(CraftRavager ravager, int ticks) {
        ((RavagerBridge) ravager.getHandle()).bridge$setStunnedTick(ticks);
    }

    public static int getRoarTicks(CraftRavager ravager) {
        return ravager.getHandle().getRoarTick();
    }

    public static void setRoarTicks(CraftRavager ravager, int ticks) {
        ((RavagerBridge) ravager.getHandle()).bridge$setRoarTick(ticks);
    }
}
