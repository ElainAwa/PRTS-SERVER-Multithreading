/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntities;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

@Mixin(value = CraftEntity.class, remap = false)
public abstract class Paperentity_CraftEntityMixin {

    private CraftEntity self() {
        return (CraftEntity) (Object) this;
    }

    public void broadcastHurtAnimation(Collection<org.bukkit.entity.Player> players) {
        PaperEntities.broadcastHurtAnimation(this.self(), players);
    }

    public boolean collidesAt(org.bukkit.Location location) {
        return PaperEntities.collidesAt(this.self(), location);
    }

    public net.kyori.adventure.text.Component customName() {
        return PaperEntities.customName(this.self());
    }

    public void customName(net.kyori.adventure.text.Component customName) {
        PaperEntities.customName(this.self(), customName);
    }

    public boolean fromMobSpawner() {
        return PaperEntities.fromMobSpawner(this.self());
    }

    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        return PaperEntities.getEntitySpawnReason(this.self());
    }

    public org.bukkit.Location getOrigin() {
        return PaperEntities.getOrigin(this.self());
    }

    public float getPitch() {
        return PaperEntities.getPitch(this.self());
    }

    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        return PaperEntities.getScheduler(this.self());
    }

    public String getScoreboardEntryName() {
        return PaperEntities.getScoreboardEntryName(this.self());
    }

    public Set<org.bukkit.entity.Player> getTrackedPlayers() {
        return PaperEntities.getTrackedPlayers(this.self());
    }

    public double getX() {
        return PaperEntities.getX(this.self());
    }

    public double getY() {
        return PaperEntities.getY(this.self());
    }

    public float getYaw() {
        return PaperEntities.getYaw(this.self());
    }

    public double getZ() {
        return PaperEntities.getZ(this.self());
    }

    public boolean hasFixedPose() {
        return PaperEntities.hasFixedPose(this.self());
    }

    public boolean hasNoPhysics() {
        return PaperEntities.hasNoPhysics(this.self());
    }

    public boolean isFreezeTickingLocked() {
        return PaperEntities.isFreezeTickingLocked(this.self());
    }

    public boolean isInBubbleColumn() {
        return PaperEntities.isInBubbleColumn(this.self());
    }

    public boolean isInLava() {
        return PaperEntities.isInLava(this.self());
    }

    public boolean isInPowderedSnow() {
        return PaperEntities.isInPowderedSnow(this.self());
    }

    public boolean isInRain() {
        return PaperEntities.isInRain(this.self());
    }

    public boolean isInWaterOrBubbleColumn() {
        return PaperEntities.isInWaterOrBubbleColumn(this.self());
    }

    public boolean isInWaterOrRain() {
        return PaperEntities.isInWaterOrRain(this.self());
    }

    public boolean isInWaterOrRainOrBubbleColumn() {
        return PaperEntities.isInWaterOrRainOrBubbleColumn(this.self());
    }

    public boolean isInvisible() {
        return PaperEntities.isInvisible(this.self());
    }

    public boolean isSneaking() {
        return PaperEntities.isSneaking(this.self());
    }

    public boolean isTicking() {
        return PaperEntities.isTicking(this.self());
    }

    public boolean isUnderWater() {
        return PaperEntities.isUnderWater(this.self());
    }

    public void lockFreezeTicks(boolean locked) {
        PaperEntities.lockFreezeTicks(this.self(), locked);
    }

    public net.kyori.adventure.text.Component name() {
        return PaperEntities.name(this.self());
    }

    public void setInvisible(boolean invisible) {
        PaperEntities.setInvisible(this.self(), invisible);
    }

    public void setNoPhysics(boolean noPhysics) {
        PaperEntities.setNoPhysics(this.self(), noPhysics);
    }

    public void setPose(org.bukkit.entity.Pose pose, boolean fixed) {
        PaperEntities.setPose(this.self(), pose, fixed);
    }

    public void setSneaking(boolean sneaking) {
        PaperEntities.setSneaking(this.self(), sneaking);
    }

    public boolean spawnAt(
        org.bukkit.Location location,
        org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason
    ) {
        return PaperEntities.spawnAt(this.self(), location, reason);
    }

    public net.kyori.adventure.text.Component teamDisplayName() {
        return PaperEntities.teamDisplayName(this.self());
    }

    public boolean teleport(
        org.bukkit.Location location,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause cause,
        io.papermc.paper.entity.TeleportFlag[] flags
    ) {
        return PaperEntities.teleport(this.self(), location, cause, flags);
    }

    public CompletableFuture<Boolean> teleportAsync(
        org.bukkit.Location location,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause cause,
        io.papermc.paper.entity.TeleportFlag[] flags
    ) {
        // PaperLib calls the two-argument default, which lands here.
        return PaperEntities.teleportAsync(this.self(), location, cause);
    }

    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox boundingBox) {
        return PaperEntities.wouldCollideUsing(this.self(), boundingBox);
    }
}
