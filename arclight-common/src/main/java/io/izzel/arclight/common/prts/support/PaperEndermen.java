/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.EnderManBridge;
import org.bukkit.craftbukkit.v.entity.CraftEnderman;

public final class PaperEndermen {

    private PaperEndermen() {
    }

    public static boolean teleportRandomly(CraftEnderman enderman) {
        return ((EnderManBridge) enderman.getHandle()).bridge$teleport();
    }

    public static boolean isScreaming(CraftEnderman enderman) {
        return enderman.getHandle().isCreepy();
    }

    public static void setScreaming(CraftEnderman enderman, boolean screaming) {
        ((EnderManBridge) enderman.getHandle()).bridge$setCreepy(screaming);
    }

    public static boolean hasBeenStaredAt(CraftEnderman enderman) {
        return enderman.getHandle().hasBeenStaredAt();
    }

    public static void setHasBeenStaredAt(CraftEnderman enderman, boolean hasBeenStaredAt) {
        ((EnderManBridge) enderman.getHandle()).bridge$setHasBeenStaredAt(hasBeenStaredAt);
    }
}
