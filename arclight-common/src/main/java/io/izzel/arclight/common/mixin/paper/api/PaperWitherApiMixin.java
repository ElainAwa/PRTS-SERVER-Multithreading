/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Wither.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Wither.class, remap = false)
public interface PaperWitherApiMixin {

    public default boolean isCharged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getInvulnerableTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setInvulnerableTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canTravelThroughPortals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanTravelThroughPortals(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void enterInvulnerabilityPhase() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
