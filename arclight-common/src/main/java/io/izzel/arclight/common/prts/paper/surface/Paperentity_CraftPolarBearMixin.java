/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperPolarBears;
import org.bukkit.craftbukkit.v.entity.CraftPolarBear;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftPolarBear.class, remap = false)
public abstract class Paperentity_CraftPolarBearMixin {

    private CraftPolarBear self() {
        return (CraftPolarBear) (Object) this;
    }

    public boolean isStanding() {
        return PaperPolarBears.isStanding(this.self());
    }

    public void setStanding(boolean arg0) {
        PaperPolarBears.setStanding(this.self(), arg0);
    }
}
