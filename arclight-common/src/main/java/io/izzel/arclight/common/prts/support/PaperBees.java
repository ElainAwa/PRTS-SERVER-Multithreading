/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.BeeBridge;
import net.kyori.adventure.util.TriState;
import org.bukkit.craftbukkit.v.entity.CraftBee;

public final class PaperBees {

    private PaperBees() {
    }

    public static void setRollingOverride(CraftBee bee, TriState rolling) {
        BeeBridge bridge = bridge(bee);
        bridge.bridge$setRollingOverride(rolling);
        bridge.bridge$setRolling(bridge.bridge$isRolling());
    }

    public static boolean isRolling(CraftBee bee) {
        BeeBridge bridge = bridge(bee);
        return bridge.bridge$getRollingOverride().toBooleanOrElse(bridge.bridge$isRolling());
    }

    public static TriState getRollingOverride(CraftBee bee) {
        return bridge(bee).bridge$getRollingOverride();
    }

    public static void setCropsGrownSincePollination(CraftBee bee, int crops) {
        bridge(bee).bridge$setCropsGrownSincePollination(crops);
    }

    public static int getCropsGrownSincePollination(CraftBee bee) {
        return bridge(bee).bridge$getCropsGrownSincePollination();
    }

    public static void setTicksSincePollination(CraftBee bee, int ticks) {
        bridge(bee).bridge$setTicksSincePollination(ticks);
    }

    public static int getTicksSincePollination(CraftBee bee) {
        return bridge(bee).bridge$getTicksSincePollination();
    }

    private static BeeBridge bridge(CraftBee bee) {
        return (BeeBridge) bee.getHandle();
    }
}
