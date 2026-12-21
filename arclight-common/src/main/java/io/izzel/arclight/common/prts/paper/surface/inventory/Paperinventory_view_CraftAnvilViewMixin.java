/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperAnvils;
import org.bukkit.craftbukkit.v.inventory.view.CraftAnvilView;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftAnvilView.class, remap = false)
public abstract class Paperinventory_view_CraftAnvilViewMixin {

    private CraftAnvilView self() {
        return (CraftAnvilView) (Object) this;
    }

    public void bypassEnchantmentLevelRestriction(boolean arg0) {
        PaperAnvils.bypassEnchantmentLevelRestriction(this.self(), arg0);
    }

    public boolean bypassesEnchantmentLevelRestriction() {
        return PaperAnvils.bypassesEnchantmentLevelRestriction(this.self());
    }
}
