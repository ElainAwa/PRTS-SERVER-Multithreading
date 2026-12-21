/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockData;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftDecoratedPot.class, remap = false)
public abstract class Paperblock_impl_CraftDecoratedPotMixin {

    private CraftBlockData self() {
        return (CraftBlockData) (Object) this;
    }

    public boolean isCracked() {
        return PaperBlockData.isCracked(this.self());
    }

    public void setCracked(boolean arg0) {
        PaperBlockData.setCracked(this.self(), arg0);
    }
}
