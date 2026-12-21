/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftEnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftEnderDragon.class, remap = false)
public abstract class Paperentity_CraftEnderDragonMixin {

    @Shadow
    public abstract EnderDragon getHandle();

    public Location getPodium() {
        BlockPos origin = this.getHandle().getFightOrigin();
        return new Location(
            ((CraftEnderDragon) (Object) this).getWorld(),
            origin.getX(),
            origin.getY(),
            origin.getZ()
        );
    }

    public void setPodium(Location location) {
        if (location == null) {
            this.getHandle().setFightOrigin(BlockPos.ZERO);
            return;
        }
        this.getHandle().setFightOrigin(BlockPos.containing(location.getX(), location.getY(), location.getZ()));
    }
}
