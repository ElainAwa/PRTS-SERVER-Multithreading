/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.AbstractSkeleton.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.AbstractSkeleton.class, remap = false)
public interface PaperAbstractSkeletonApiMixin {

    public default boolean shouldBurnInDay() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setShouldBurnInDay(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
