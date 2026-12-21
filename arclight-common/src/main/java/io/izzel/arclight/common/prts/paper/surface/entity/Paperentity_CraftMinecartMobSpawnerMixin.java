/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperSpawners;
import net.minecraft.world.entity.vehicle.MinecartSpawner;
import org.bukkit.craftbukkit.v.entity.CraftMinecart;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(targets = "org.bukkit.craftbukkit.v.entity.CraftMinecartMobSpawner", remap = false)
public abstract class Paperentity_CraftMinecartMobSpawnerMixin {

    private MinecartSpawner handle() {
        return (MinecartSpawner) ((CraftMinecart) (Object) this).getHandle();
    }

    public boolean isActivated() {
        MinecartSpawner minecart = this.handle();
        return PaperSpawners.isActivated(minecart.getSpawner(), minecart.level(), minecart.blockPosition());
    }

    public void resetTimer() {
        MinecartSpawner minecart = this.handle();
        PaperSpawners.resetTimer(minecart.getSpawner(), minecart.level(), minecart.blockPosition());
    }

    public void setSpawnedItem(org.bukkit.inventory.ItemStack arg0) {
        MinecartSpawner minecart = this.handle();
        PaperSpawners.setSpawnedItem(minecart.getSpawner(), minecart.level(), minecart.blockPosition(), arg0);
    }
}
