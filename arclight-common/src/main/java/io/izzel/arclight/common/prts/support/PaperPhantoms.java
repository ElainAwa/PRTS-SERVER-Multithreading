/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.monster.PhantomBridge;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftPhantom;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperPhantoms {

    private PaperPhantoms() {
    }

    public static java.util.UUID getSpawningEntity(CraftPhantom phantom) {
        return ((PhantomBridge) phantom.getHandle()).bridge$getSpawningEntity();
    }

    public static boolean shouldBurnInDay(CraftPhantom phantom) {
        return ((PhantomBridge) phantom.getHandle()).bridge$shouldBurnInDay();
    }

    public static void setShouldBurnInDay(CraftPhantom phantom, boolean shouldBurnInDay) {
        ((PhantomBridge) phantom.getHandle()).bridge$setShouldBurnInDay(shouldBurnInDay);
    }

    public static Location getAnchorLocation(CraftPhantom phantom) {
        PhantomBridge handle = (PhantomBridge) phantom.getHandle();
        return CraftLocation.toBukkit(handle.bridge$getAnchorPoint(), phantom.getWorld());
    }

    public static void setAnchorLocation(CraftPhantom phantom, Location location) {
        Preconditions.checkArgument(location != null, "location cannot be null");
        PhantomBridge handle = (PhantomBridge) phantom.getHandle();
        handle.bridge$setAnchorPoint(CraftLocation.toBlockPosition(location));
    }
}
