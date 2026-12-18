/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.view.CraftAnvilView.class, remap = false)
public abstract class Paperinventory_view_CraftAnvilViewMixin {

    public void bypassEnchantmentLevelRestriction(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean bypassesEnchantmentLevelRestriction() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
