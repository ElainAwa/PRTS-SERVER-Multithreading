/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Damageable.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Damageable.class, remap = false)
public interface PaperDamageableApiMixin {

    public default void heal(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void heal(double arg0, org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
