package io.izzel.arclight.common.mod.server.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntities;
import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;

import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.entity.CraftAbstractWindCharge;
import org.bukkit.util.Vector;

public class ArclightModWindCharge extends CraftAbstractWindCharge {

    public ArclightModWindCharge(CraftServer server, AbstractWindCharge entity) {
        super(server, entity);
    }

    @Override
    public Vector getPower() {
        return this.getAcceleration();
    }

    @Override
    public void broadcastHurtAnimation(java.util.Collection<org.bukkit.entity.Player> arg0) {
        PaperEntities.broadcastHurtAnimation(this, arg0);
    }

    @Override
    public boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        return PaperEntityMiscHelpers.Projectiles.canHitEntity(this, arg0);
    }

    @Override
    public boolean collidesAt(org.bukkit.Location arg0) {
        return PaperEntities.collidesAt(this, arg0);
    }

    @Override
    public boolean fromMobSpawner() {
        return PaperEntities.fromMobSpawner(this);
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        return PaperEntities.getEntitySpawnReason(this);
    }

    @Override
    public org.bukkit.Location getOrigin() {
        return PaperEntities.getOrigin(this);
    }

    @Override
    public java.util.UUID getOwnerUniqueId() {
        return PaperEntityMiscHelpers.Projectiles.getOwnerUniqueId(this);
    }

    @Override
    public float getPitch() {
        return PaperEntities.getPitch(this);
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        return PaperEntities.getScheduler(this);
    }

    @Override
    public java.lang.String getScoreboardEntryName() {
        return PaperEntities.getScoreboardEntryName(this);
    }

    @Override
    public java.util.Set<org.bukkit.entity.Player> getTrackedPlayers() {
        return PaperEntities.getTrackedPlayers(this);
    }

    @Override
    public double getX() {
        return PaperEntities.getX(this);
    }

    @Override
    public double getY() {
        return PaperEntities.getY(this);
    }

    @Override
    public float getYaw() {
        return PaperEntities.getYaw(this);
    }

    @Override
    public double getZ() {
        return PaperEntities.getZ(this);
    }

    @Override
    public boolean hasBeenShot() {
        return PaperEntityMiscHelpers.Projectiles.hasBeenShot(this);
    }

    @Override
    public boolean hasFixedPose() {
        return PaperEntities.hasFixedPose(this);
    }

    @Override
    public boolean hasLeftShooter() {
        return PaperEntityMiscHelpers.Projectiles.hasLeftShooter(this);
    }

    @Override
    public boolean hasNoPhysics() {
        return PaperEntities.hasNoPhysics(this);
    }

    @Override
    public void hitEntity(org.bukkit.entity.Entity arg0) {
        PaperEntityMiscHelpers.Projectiles.hitEntity(this, arg0);
    }

    @Override
    public void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        PaperEntityMiscHelpers.Projectiles.hitEntity(this, arg0, arg1);
    }

    @Override
    public boolean isFreezeTickingLocked() {
        return PaperEntities.isFreezeTickingLocked(this);
    }

    @Override
    public boolean isInBubbleColumn() {
        return PaperEntities.isInBubbleColumn(this);
    }

    @Override
    public boolean isInLava() {
        return PaperEntities.isInLava(this);
    }

    @Override
    public boolean isInPowderedSnow() {
        return PaperEntities.isInPowderedSnow(this);
    }

    @Override
    public boolean isInRain() {
        return PaperEntities.isInRain(this);
    }

    @Override
    public boolean isInvisible() {
        return PaperEntities.isInvisible(this);
    }

    @Override
    public boolean isInWaterOrBubbleColumn() {
        return PaperEntities.isInWaterOrBubbleColumn(this);
    }

    @Override
    public boolean isInWaterOrRain() {
        return PaperEntities.isInWaterOrRain(this);
    }

    @Override
    public boolean isInWaterOrRainOrBubbleColumn() {
        return PaperEntities.isInWaterOrRainOrBubbleColumn(this);
    }

    @Override
    public boolean isSneaking() {
        return PaperEntities.isSneaking(this);
    }

    @Override
    public boolean isTicking() {
        return PaperEntities.isTicking(this);
    }

    @Override
    public boolean isUnderWater() {
        return PaperEntities.isUnderWater(this);
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        PaperEntities.lockFreezeTicks(this, arg0);
    }

    @Override
    public void setHasBeenShot(boolean arg0) {
        PaperEntityMiscHelpers.Projectiles.setHasBeenShot(this, arg0);
    }

    @Override
    public void setHasLeftShooter(boolean arg0) {
        PaperEntityMiscHelpers.Projectiles.setHasLeftShooter(this, arg0);
    }

    @Override
    public void setInvisible(boolean arg0) {
        PaperEntities.setInvisible(this, arg0);
    }

    @Override
    public void setNoPhysics(boolean arg0) {
        PaperEntities.setNoPhysics(this, arg0);
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        PaperEntities.setPose(this, arg0, arg1);
    }

    @Override
    public void setPower(org.bukkit.util.Vector arg0) {
        this.setAcceleration(arg0);
    }

    @Override
    public void setSneaking(boolean arg0) {
        PaperEntities.setSneaking(this, arg0);
    }

    @Override
    public boolean spawnAt(org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        return PaperEntities.spawnAt(this, arg0, arg1);
    }

    @Override
    public net.kyori.adventure.text.Component teamDisplayName() {
        return PaperEntities.teamDisplayName(this);
    }

    @Override
    public boolean teleport(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        return PaperEntities.teleport(this, arg0, arg1, arg2);
    }

    @Override
    public java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        return PaperEntities.teleportAsync(this, arg0, arg1);
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        return PaperEntities.wouldCollideUsing(this, arg0);
    }

    @Override
    public net.kyori.adventure.text.Component name() {
        return PaperEntities.name(this);
    }

    @Override
    public net.kyori.adventure.text.Component customName() {
        return PaperEntities.customName(this);
    }

    @Override
    public void customName(net.kyori.adventure.text.Component customName) {
        PaperEntities.customName(this, customName);
    }
}
