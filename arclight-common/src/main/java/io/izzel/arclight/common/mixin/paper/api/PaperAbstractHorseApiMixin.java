/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.AbstractHorse.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.AbstractHorse.class, remap = false)
public interface PaperAbstractHorseApiMixin {

    public default boolean isEatingGrass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setEatingGrass(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isRearing() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRearing(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isEating() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setEating(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
