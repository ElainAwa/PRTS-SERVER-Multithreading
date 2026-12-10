/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.event.player.PlayerItemConsumeEvent.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.event.player.PlayerItemConsumeEvent.class, remap = false)
public abstract class PaperPlayerItemConsumeEventApiMixin {

    public org.bukkit.inventory.ItemStack getReplacement() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setReplacement(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
