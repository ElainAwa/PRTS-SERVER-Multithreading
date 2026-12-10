/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerShearEntityEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerShearEntityEvent.class, remap = false)
public abstract class PaperPlayerShearEntityEventApiMixin {

    public java.util.List<org.bukkit.inventory.ItemStack> getDrops() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDrops(java.util.List<org.bukkit.inventory.ItemStack> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
