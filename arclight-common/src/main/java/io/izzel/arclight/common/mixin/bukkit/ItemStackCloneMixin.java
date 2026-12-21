/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.bukkit;

import org.bukkit.inventory.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ItemStack.class, remap = false)
public abstract class ItemStackCloneMixin {

    // Paper ItemStack.clone delegates to craftDelegate, so CraftItemStack needs Object.clone directly.
    public Object arclight$objectClone() throws CloneNotSupportedException {
        return super.clone();
    }
}
