/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Bee.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Bee.class, remap = false)
public interface PaperBeeApiMixin {

    public default void setRollingOverride(net.kyori.adventure.util.TriState arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.util.TriState getRollingOverride() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isRolling() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCropsGrownSincePollination(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getCropsGrownSincePollination() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTicksSincePollination(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTicksSincePollination() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
