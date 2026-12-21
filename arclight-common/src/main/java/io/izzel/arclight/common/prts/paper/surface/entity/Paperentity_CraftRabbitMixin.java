/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftRabbit;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftRabbit.class, remap = false)
public abstract class Paperentity_CraftRabbitMixin {

    private CraftRabbit self() {
        return (CraftRabbit) (Object) this;
    }

    public int getMoreCarrotTicks() {
        return PaperMobHelpers.Rabbits.getMoreCarrotTicks(this.self());
    }

    public void setMoreCarrotTicks(int arg0) {
        PaperMobHelpers.Rabbits.setMoreCarrotTicks(this.self(), arg0);
    }
}
