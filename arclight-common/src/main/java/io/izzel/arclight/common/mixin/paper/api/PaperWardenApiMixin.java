/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Warden.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Warden.class, remap = false)
public interface PaperWardenApiMixin {

    public default int getHighestAnger() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
