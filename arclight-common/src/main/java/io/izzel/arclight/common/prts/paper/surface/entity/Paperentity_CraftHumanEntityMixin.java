/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperHumanEntities;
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

    private CraftHumanEntity self() {
        return (CraftHumanEntity) (Object) this;
    }

    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason reason) {
        PaperHumanEntities.closeInventory(this.self(), reason);
    }

    public org.bukkit.entity.FishHook getFishHook() {
        return PaperHumanEntities.getFishHook(this.self());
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
        return PaperHumanEntities.isDeeplySleeping(this.self());
    }

    public void openSign(org.bukkit.block.Sign sign, org.bukkit.block.sign.Side side) {
        PaperHumanEntities.openSign(this.self(), sign, side);
    }

    public org.bukkit.entity.Entity releaseLeftShoulderEntity() {
        return PaperHumanEntities.releaseLeftShoulderEntity(this.self());
    }

    public org.bukkit.entity.Entity releaseRightShoulderEntity() {
        return PaperHumanEntities.releaseRightShoulderEntity(this.self());
    }

    public void setHurtDirection(float hurtDirection) {
        PaperHumanEntities.setHurtDirection(this.self(), hurtDirection);
    }
}
