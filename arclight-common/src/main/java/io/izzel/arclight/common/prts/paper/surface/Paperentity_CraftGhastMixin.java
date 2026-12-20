/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperGhasts;
import org.bukkit.craftbukkit.v.entity.CraftGhast;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftGhast.class, remap = false)
public abstract class Paperentity_CraftGhastMixin {

    private CraftGhast self() {
        return (CraftGhast) (Object) this;
    }

    public int getExplosionPower() {
        return PaperGhasts.getExplosionPower(this.self());
    }

    public void setExplosionPower(int arg0) {
        PaperGhasts.setExplosionPower(this.self(), arg0);
    }
}
