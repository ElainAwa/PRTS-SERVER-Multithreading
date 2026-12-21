/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.block;

import io.izzel.arclight.common.prts.papersupport.PaperSpawners;
import org.bukkit.craftbukkit.v.block.CraftCreatureSpawner;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.block.CraftCreatureSpawner.class, remap = false)
public abstract class Paperblock_CraftCreatureSpawnerMixin {

    private CraftCreatureSpawner self() {
        return (CraftCreatureSpawner) (Object) this;
    }

    public boolean isActivated() {
        return PaperSpawners.isActivated(this.self());
    }

    public void resetTimer() {
        PaperSpawners.resetTimer(this.self());
    }

    public void setSpawnedItem(org.bukkit.inventory.ItemStack arg0) {
        PaperSpawners.setSpawnedItem(this.self(), arg0);
    }
}
