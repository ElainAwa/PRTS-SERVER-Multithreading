/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftChicken.class, remap = false)
public abstract class Paperentity_CraftChickenMixin {

    public int getEggLayTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isChickenJockey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEggLayTime(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setIsChickenJockey(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
