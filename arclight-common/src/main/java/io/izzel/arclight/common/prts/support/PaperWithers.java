/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.boss.wither.WitherBossBridge;
import org.bukkit.craftbukkit.v.entity.CraftWither;

public final class PaperWithers {

    private PaperWithers() {
    }

    public static boolean isCharged(CraftWither wither) {
        return wither.getHandle().isPowered();
    }

    public static int getInvulnerableTicks(CraftWither wither) {
        return wither.getHandle().getInvulnerableTicks();
    }

    public static void setInvulnerableTicks(CraftWither wither, int ticks) {
        wither.getHandle().setInvulnerableTicks(ticks);
    }

    public static void enterInvulnerabilityPhase(CraftWither wither) {
        wither.getHandle().makeInvulnerable();
    }

    public static boolean canTravelThroughPortals(CraftWither wither) {
        return ((WitherBossBridge) wither.getHandle()).bridge$canTravelThroughPortals();
    }

    public static void setCanTravelThroughPortals(CraftWither wither, boolean canPortal) {
        ((WitherBossBridge) wither.getHandle()).bridge$setCanTravelThroughPortals(canPortal);
    }
}
