/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.block.data.type.PinkPetals.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.block.data.type.PinkPetals.class, remap = false)
public interface PaperPinkPetalsApiMixin {

    public default int getMinimumFlowerAmount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
