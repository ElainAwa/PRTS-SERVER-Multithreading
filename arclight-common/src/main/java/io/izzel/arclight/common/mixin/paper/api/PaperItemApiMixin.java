/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Item.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Item.class, remap = false)
public interface PaperItemApiMixin {

    public default boolean canMobPickup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanMobPickup(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canPlayerPickup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanPlayerPickup(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean willAge() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWillAge(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getHealth() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHealth(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
