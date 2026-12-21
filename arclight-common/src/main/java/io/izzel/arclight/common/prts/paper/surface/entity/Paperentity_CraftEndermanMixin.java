/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperMobHelpers;
import org.bukkit.craftbukkit.v.entity.CraftEnderman;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderman.class, remap = false)
public abstract class Paperentity_CraftEndermanMixin {

    private CraftEnderman self() {
        return (CraftEnderman) (Object) this;
    }

    public boolean hasBeenStaredAt() {
        return PaperMobHelpers.Endermen.hasBeenStaredAt(this.self());
    }

    public boolean isScreaming() {
        return PaperMobHelpers.Endermen.isScreaming(this.self());
    }

    public void setHasBeenStaredAt(boolean arg0) {
        PaperMobHelpers.Endermen.setHasBeenStaredAt(this.self(), arg0);
    }

    public void setScreaming(boolean arg0) {
        PaperMobHelpers.Endermen.setScreaming(this.self(), arg0);
    }

    public boolean teleportRandomly() {
        return PaperMobHelpers.Endermen.teleportRandomly(this.self());
    }
}
