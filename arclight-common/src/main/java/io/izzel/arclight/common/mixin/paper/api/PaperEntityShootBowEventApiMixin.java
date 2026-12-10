/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.entity.EntityShootBowEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.entity.EntityShootBowEvent.class, remap = false)
public abstract class PaperEntityShootBowEventApiMixin {

    public void setConsumeArrow(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean getConsumeArrow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getArrowItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
