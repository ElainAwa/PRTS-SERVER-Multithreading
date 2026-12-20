/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperTridents;
import org.bukkit.craftbukkit.v.entity.CraftTrident;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTrident.class, remap = false)
public abstract class Paperentity_CraftTridentMixin {

    private CraftTrident self() {
        return (CraftTrident) (Object) this;
    }

    public int getLoyaltyLevel() {
        return PaperTridents.getLoyaltyLevel(this.self());
    }

    public boolean hasDealtDamage() {
        return PaperTridents.hasDealtDamage(this.self());
    }

    public boolean hasGlint() {
        return PaperTridents.hasGlint(this.self());
    }

    public void setGlint(boolean arg0) {
        PaperTridents.setGlint(this.self(), arg0);
    }

    public void setHasDealtDamage(boolean arg0) {
        PaperTridents.setHasDealtDamage(this.self(), arg0);
    }

    public void setLoyaltyLevel(int arg0) {
        PaperTridents.setLoyaltyLevel(this.self(), arg0);
    }
}
