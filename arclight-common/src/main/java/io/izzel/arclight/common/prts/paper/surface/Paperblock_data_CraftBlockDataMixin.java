/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.data.CraftBlockData.class, remap = false)
public abstract class Paperblock_data_CraftBlockDataMixin {

    public org.bukkit.util.VoxelShape getCollisionShape(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getDestroySpeed(org.bukkit.inventory.ItemStack arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRandomlyTicked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
