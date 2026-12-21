/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.world.entity.vehicle.MinecartFurnace;
import org.bukkit.craftbukkit.v.entity.CraftMinecartFurnace;

public final class PaperMinecartFurnaces {

    private PaperMinecartFurnaces() {
    }

    public static double getPushX(CraftMinecartFurnace minecart) {
        return handle(minecart).xPush;
    }

    public static double getPushZ(CraftMinecartFurnace minecart) {
        return handle(minecart).zPush;
    }

    public static void setPushX(CraftMinecartFurnace minecart, double pushX) {
        handle(minecart).xPush = pushX;
    }

    public static void setPushZ(CraftMinecartFurnace minecart, double pushZ) {
        handle(minecart).zPush = pushZ;
    }

    private static MinecartFurnace handle(CraftMinecartFurnace minecart) {
        return minecart.getHandle();
    }
}
