/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.EnderSignal.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.EnderSignal.class, remap = false)
public interface PaperEnderSignalApiMixin {

    public default void setTargetLocation(org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
