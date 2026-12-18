/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftThrownPotion.class, remap = false)
public abstract class Paperentity_CraftThrownPotionMixin {

    public org.bukkit.inventory.meta.PotionMeta getPotionMeta() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPotionMeta(org.bukkit.inventory.meta.PotionMeta arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void splash() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
