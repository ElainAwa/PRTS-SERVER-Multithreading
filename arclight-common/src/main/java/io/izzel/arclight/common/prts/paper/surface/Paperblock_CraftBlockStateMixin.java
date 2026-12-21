/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperBlockStates;
import org.bukkit.craftbukkit.v.block.CraftBlockState;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftBlockState.class, remap = false)
public abstract class Paperblock_CraftBlockStateMixin {

    private CraftBlockState self() {
        return (CraftBlockState) (Object) this;
    }

    public java.util.Collection getDrops(org.bukkit.inventory.ItemStack arg0, org.bukkit.entity.Entity arg1) {
        return PaperBlockStates.getDrops(this.self(), arg0, arg1);
    }

    public boolean isCollidable() {
        return PaperBlockStates.isCollidable(this.self());
    }
}
