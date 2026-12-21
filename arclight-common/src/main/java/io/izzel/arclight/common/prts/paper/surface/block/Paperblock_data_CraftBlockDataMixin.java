/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperBlockData;
import org.bukkit.craftbukkit.v.block.data.CraftBlockData;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.data.CraftBlockData.class, remap = false)
public abstract class Paperblock_data_CraftBlockDataMixin {

    private CraftBlockData self() {
        return (CraftBlockData) (Object) this;
    }

    public org.bukkit.util.VoxelShape getCollisionShape(org.bukkit.Location arg0) {
        return PaperBlockData.getCollisionShape(this.self(), arg0);
    }

    public float getDestroySpeed(org.bukkit.inventory.ItemStack arg0, boolean arg1) {
        return PaperBlockData.getDestroySpeed(this.self(), arg0, arg1);
    }

    public boolean isRandomlyTicked() {
        return PaperBlockData.isRandomlyTicked(this.self());
    }
}
