/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.FishHook.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.FishHook.class, remap = false)
public interface PaperFishHookApiMixin {

    public default int getWaitTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setWaitTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTimeUntilBite() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTimeUntilBite(int arg0) throws java.lang.IllegalArgumentException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetFishingState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
