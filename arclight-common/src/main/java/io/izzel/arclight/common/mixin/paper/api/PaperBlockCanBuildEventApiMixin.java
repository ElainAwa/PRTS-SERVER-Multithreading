/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.block.BlockCanBuildEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.block.BlockCanBuildEvent.class, remap = false)
public abstract class PaperBlockCanBuildEventApiMixin {

    public org.bukkit.inventory.EquipmentSlot getHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
