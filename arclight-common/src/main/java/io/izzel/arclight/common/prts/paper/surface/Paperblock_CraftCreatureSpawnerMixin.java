/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCreatureSpawner.class, remap = false)
public abstract class Paperblock_CraftCreatureSpawnerMixin {

    public boolean isActivated() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetTimer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSpawnedItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
