/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Skeleton.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Skeleton.class, remap = false)
public interface PaperSkeletonApiMixin {

    public default int inPowderedSnowTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
