/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperTeleports;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.CraftEntity.class, remap = false)
public abstract class Paperentity_CraftEntityMixin {

    public void broadcastHurtAnimation(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean collidesAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void customName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean fromMobSpawner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getOrigin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getScoreboardEntryName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getTrackedPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getY() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasFixedPose() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasNoPhysics() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isFreezeTickingLocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInLava() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInPowderedSnow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInWaterOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInWaterOrRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInWaterOrRainOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isInvisible() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isSneaking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTicking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isUnderWater() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void lockFreezeTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component name() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setInvisible(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNoPhysics(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setSneaking(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean spawnAt(org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component teamDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean teleport(
            org.bukkit.Location arg0,
            org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
            io.papermc.paper.entity.TeleportFlag[] arg2
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.concurrent.CompletableFuture teleportAsync(
            org.bukkit.Location arg0,
            org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
            io.papermc.paper.entity.TeleportFlag[] arg2
    ) {
        // PaperLib calls the two-argument default, which lands here.
        return PaperTeleports.teleportAsync((CraftEntity) (Object) this, arg0, arg1);
    }

    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
