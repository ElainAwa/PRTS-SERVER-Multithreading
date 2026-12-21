/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperTadpoles;
import org.bukkit.craftbukkit.v.entity.CraftTadpole;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = CraftTadpole.class, remap = false)
public abstract class Paperentity_CraftTadpoleMixin {

    private CraftTadpole self() {
        return (CraftTadpole) (Object) this;
    }

    public boolean getAgeLock() {
        return PaperTadpoles.getAgeLock(this.self());
    }

    public void setAgeLock(boolean arg0) {
        PaperTadpoles.setAgeLock(this.self(), arg0);
    }
}
