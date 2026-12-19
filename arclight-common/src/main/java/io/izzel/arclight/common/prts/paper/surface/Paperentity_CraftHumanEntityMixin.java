/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.v.util.CraftLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CraftHumanEntity.class, remap = false)
public abstract class Paperentity_CraftHumanEntityMixin {

    @Shadow
    public abstract Player getHandle();

    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.FishHook getFishHook() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public Location getPotentialBedLocation() {
        if (!(this.getHandle() instanceof ServerPlayer player)) {
            return null;
        }
        BlockPos bed = player.getRespawnPosition();
        if (bed == null) {
            return null;
        }
        ServerLevel world = player.server.getLevel(player.getRespawnDimension());
        if (world == null) {
            return null;
        }
        // Paper returns the stored respawn block and does not check that the bed still exists.
        return CraftLocation.toBukkit(bed, world);
    }

    public boolean isDeeplySleeping() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void openSign(org.bukkit.block.Sign arg0, org.bukkit.block.sign.Side arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity releaseRightShoulderEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHurtDirection(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
