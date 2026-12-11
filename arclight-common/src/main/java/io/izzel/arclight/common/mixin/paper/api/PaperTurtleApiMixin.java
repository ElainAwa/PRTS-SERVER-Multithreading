/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Turtle.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Turtle.class, remap = false)
public interface PaperTurtleApiMixin {

    public default org.bukkit.Location getHome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHome(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isGoingHome() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isDigging() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasEgg(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
