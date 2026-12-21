/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperSimpleApis;
import org.bukkit.craftbukkit.v.inventory.CraftItemType;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftItemType.class, remap = false)
public abstract class Paperinventory_CraftItemTypeMixin {

    private CraftItemType<?> self() {
        return (CraftItemType<?>) (Object) this;
    }

    public com.google.common.collect.Multimap getDefaultAttributeModifiers() {
        return PaperSimpleApis.defaultAttributes(this.self());
    }

    public org.bukkit.inventory.ItemRarity getItemRarity() {
        return PaperSimpleApis.itemRarity(this.self());
    }
}
