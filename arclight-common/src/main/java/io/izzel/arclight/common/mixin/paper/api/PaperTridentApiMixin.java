/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Trident.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Trident.class, remap = false)
public interface PaperTridentApiMixin {

    public default boolean hasGlint() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setGlint(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getLoyaltyLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLoyaltyLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasDealtDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasDealtDamage(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDamage(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
