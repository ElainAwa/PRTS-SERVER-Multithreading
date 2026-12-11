/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Firework.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Firework.class, remap = false)
public interface PaperFireworkApiMixin {

    public default java.util.UUID getSpawningEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.LivingEntity getBoostedEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTicksFlown() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTicksFlown(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTicksToDetonate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setTicksToDetonate(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
