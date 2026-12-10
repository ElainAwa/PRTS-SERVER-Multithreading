/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.inventory.FurnaceBurnEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.inventory.FurnaceBurnEvent.class, remap = false)
public abstract class PaperFurnaceBurnEventApiMixin {

    public boolean willConsumeFuel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setConsumeFuel(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
