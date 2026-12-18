/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftItemType.class, remap = false)
public abstract class Paperinventory_CraftItemTypeMixin {

    public com.google.common.collect.Multimap getDefaultAttributeModifiers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemRarity getItemRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
