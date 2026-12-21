/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.view.CraftEnchantmentView.class, remap = false)
public abstract class Paperinventory_view_CraftEnchantmentViewMixin {

    public void setEnchantmentSeed(int arg0) {
        ((net.minecraft.world.inventory.EnchantmentMenu)
            ((org.bukkit.craftbukkit.v.inventory.view.CraftEnchantmentView) (Object) this).getHandle())
            .enchantmentSeed.set(arg0);
    }
}
