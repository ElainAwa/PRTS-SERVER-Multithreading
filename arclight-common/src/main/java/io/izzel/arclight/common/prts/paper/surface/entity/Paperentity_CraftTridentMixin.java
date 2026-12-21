/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.CraftTrident;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftTrident.class, remap = false)
public abstract class Paperentity_CraftTridentMixin {

    private CraftTrident self() {
        return (CraftTrident) (Object) this;
    }

    public int getLoyaltyLevel() {
        return PaperEntityMiscHelpers.Tridents.getLoyaltyLevel(this.self());
    }

    public boolean hasDealtDamage() {
        return PaperEntityMiscHelpers.Tridents.hasDealtDamage(this.self());
    }

    public boolean hasGlint() {
        return PaperEntityMiscHelpers.Tridents.hasGlint(this.self());
    }

    public void setGlint(boolean arg0) {
        PaperEntityMiscHelpers.Tridents.setGlint(this.self(), arg0);
    }

    public void setHasDealtDamage(boolean arg0) {
        PaperEntityMiscHelpers.Tridents.setHasDealtDamage(this.self(), arg0);
    }

    public void setLoyaltyLevel(int arg0) {
        PaperEntityMiscHelpers.Tridents.setLoyaltyLevel(this.self(), arg0);
    }
}
