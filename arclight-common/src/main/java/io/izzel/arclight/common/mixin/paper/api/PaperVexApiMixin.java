/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Vex.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Vex.class, remap = false)
public interface PaperVexApiMixin {

    public default org.bukkit.entity.Mob getSummoner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSummoner(org.bukkit.entity.Mob arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasLimitedLifetime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLimitedLifetime(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getLimitedLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLimitedLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
