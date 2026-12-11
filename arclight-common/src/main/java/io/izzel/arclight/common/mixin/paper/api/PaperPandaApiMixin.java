/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Panda.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Panda.class, remap = false)
public interface PaperPandaApiMixin {

    public default void setSneezeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getSneezeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setEatingTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getEatingTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setUnhappyTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setIsOnBack(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setIsSitting(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSitting(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isSitting() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Panda.Gene getCombinedGene() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
