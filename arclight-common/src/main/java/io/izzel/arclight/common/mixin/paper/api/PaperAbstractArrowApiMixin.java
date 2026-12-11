/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.AbstractArrow.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.AbstractArrow.class, remap = false)
public interface PaperAbstractArrowApiMixin {

    public default org.bukkit.entity.AbstractArrow.PickupRule getPickupRule() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPickupRule(org.bukkit.entity.AbstractArrow.PickupRule arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack getItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setItemStack(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLifetimeTicks(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getLifetimeTicks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Sound getHitSound() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHitSound(org.bukkit.Sound arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setShooter(org.bukkit.projectiles.ProjectileSource arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
