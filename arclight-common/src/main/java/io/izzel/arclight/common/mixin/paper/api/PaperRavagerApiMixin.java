/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Ravager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Ravager.class, remap = false)
public interface PaperRavagerApiMixin {

    public default int getAttackTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setAttackTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getStunnedTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setStunnedTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getRoarTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRoarTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
