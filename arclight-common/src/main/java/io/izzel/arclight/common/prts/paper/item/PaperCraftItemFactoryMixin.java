/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.item;

import net.kyori.adventure.text.Component;
import org.bukkit.craftbukkit.v.inventory.CraftItemFactory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftItemFactory.class, remap = false)
public abstract class PaperCraftItemFactoryMixin {

    public Component displayName(ItemStack itemStack) {
        if (itemStack == null || !itemStack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = itemStack.getItemMeta();
        return meta == null ? null : meta.displayName();
    }
}
