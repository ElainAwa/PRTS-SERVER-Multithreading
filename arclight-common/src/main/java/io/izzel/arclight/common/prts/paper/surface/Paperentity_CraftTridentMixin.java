/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTrident.class, remap = false)
public abstract class Paperentity_CraftTridentMixin {

    public int getLoyaltyLevel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasDealtDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasGlint() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setGlint(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasDealtDamage(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLoyaltyLevel(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
