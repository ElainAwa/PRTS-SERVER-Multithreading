/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperEndermen;
import org.bukkit.craftbukkit.v.entity.CraftEnderman;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderman.class, remap = false)
public abstract class Paperentity_CraftEndermanMixin {

    private CraftEnderman self() {
        return (CraftEnderman) (Object) this;
    }

    public boolean hasBeenStaredAt() {
        return PaperEndermen.hasBeenStaredAt(this.self());
    }

    public boolean isScreaming() {
        return PaperEndermen.isScreaming(this.self());
    }

    public void setHasBeenStaredAt(boolean arg0) {
        PaperEndermen.setHasBeenStaredAt(this.self(), arg0);
    }

    public void setScreaming(boolean arg0) {
        PaperEndermen.setScreaming(this.self(), arg0);
    }

    public boolean teleportRandomly() {
        return PaperEndermen.teleportRandomly(this.self());
    }
}
