/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.Damageable.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.Damageable.class, remap = false)
public interface Paperorg_bukkit_inventory_meta_DamageableApiMixin {

    public default boolean hasDamageValue() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void resetDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
