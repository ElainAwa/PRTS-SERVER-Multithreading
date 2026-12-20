/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.ambient.BatBridge;
import net.minecraft.core.BlockPos;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftBat;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperBats {

    private PaperBats() {
    }

    public static Location getTargetLocation(CraftBat bat) {
        BlockPos pos = ((BatBridge) bat.getHandle()).bridge$getTargetPosition();
        if (pos == null) {
            return null;
        }
        return CraftLocation.toBukkit(pos, bat.getWorld());
    }

    public static void setTargetLocation(CraftBat bat, Location location) {
        BlockPos pos = location == null ? null : CraftLocation.toBlockPosition(location);
        ((BatBridge) bat.getHandle()).bridge$setTargetPosition(pos);
    }
}
