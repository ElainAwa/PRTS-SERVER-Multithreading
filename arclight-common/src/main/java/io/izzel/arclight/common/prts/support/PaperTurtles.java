/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.animal.TurtleBridge;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftTurtle;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperTurtles {

    private PaperTurtles() {
    }

    public static Location getHome(CraftTurtle turtle) {
        TurtleBridge handle = (TurtleBridge) turtle.getHandle();
        return CraftLocation.toBukkit(handle.bridge$getHomePos(), turtle.getWorld());
    }

    public static void setHome(CraftTurtle turtle, Location location) {
        turtle.getHandle().setHomePos(CraftLocation.toBlockPosition(location));
    }

    public static boolean isGoingHome(CraftTurtle turtle) {
        return ((TurtleBridge) turtle.getHandle()).bridge$isGoingHome();
    }

    public static boolean isDigging(CraftTurtle turtle) {
        return turtle.isLayingEgg();
    }

    public static void setHasEgg(CraftTurtle turtle, boolean hasEgg) {
        ((TurtleBridge) turtle.getHandle()).bridge$setHasEgg(hasEgg);
    }
}
