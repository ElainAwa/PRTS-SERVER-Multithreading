/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.monster.GhastBridge;
import org.bukkit.craftbukkit.v.entity.CraftGhast;

public final class PaperGhasts {

    private PaperGhasts() {
    }

    public static int getExplosionPower(CraftGhast ghast) {
        return ghast.getHandle().getExplosionPower();
    }

    public static void setExplosionPower(CraftGhast ghast, int explosionPower) {
        Preconditions.checkArgument(
            explosionPower >= 0 && explosionPower <= 127,
            "The explosion power has to be between 0 and 127"
        );
        ((GhastBridge) ghast.getHandle()).bridge$setExplosionPower(explosionPower);
    }
}
