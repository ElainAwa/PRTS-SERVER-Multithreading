/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperEnderSignals;
import org.bukkit.craftbukkit.v.entity.CraftEnderSignal;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEnderSignal.class, remap = false)
public abstract class Paperentity_CraftEnderSignalMixin {

    private CraftEnderSignal self() {
        return (CraftEnderSignal) (Object) this;
    }

    public void setTargetLocation(org.bukkit.Location arg0, boolean arg1) {
        PaperEnderSignals.setTargetLocation(this.self(), arg0, arg1);
    }
}
