/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockData;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.impl.CraftMangroveLeaves.class, remap = false)
public abstract class Paperblock_impl_CraftMangroveLeavesMixin {

    private CraftBlockData self() {
        return (CraftBlockData) (Object) this;
    }

    public int getMaximumDistance() {
        return PaperBlockData.maximum(this.self(), "distance");
    }

    public int getMinimumDistance() {
        return PaperBlockData.minimum(this.self(), "distance");
    }
}
