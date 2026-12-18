package io.izzel.arclight.common.mod.server.entity;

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
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void broadcastHurtAnimation(java.util.Collection<org.bukkit.entity.Player> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean collidesAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean fromMobSpawner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public org.bukkit.Location getOrigin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.lang.String getScoreboardEntryName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.Set<org.bukkit.entity.Player> getTrackedPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getY() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public float getYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public double getZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasBeenShot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasFixedPose() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasLeftShooter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean hasNoPhysics() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void hitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isFreezeTickingLocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInLava() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInPowderedSnow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInvisible() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isInWaterOrRainOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isSneaking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isTicking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean isUnderWater() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void lockFreezeTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHasBeenShot(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setHasLeftShooter(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setInvisible(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setNoPhysics(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setPower(org.bukkit.util.Vector arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setSneaking(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean spawnAt(org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component teamDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean teleport(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
        org.bukkit.Location arg0,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1,
        io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public net.kyori.adventure.text.Component name() {
        return net.kyori.adventure.text.Component.text(this.getName());
    }

    @Override
    public net.kyori.adventure.text.Component customName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void customName(net.kyori.adventure.text.Component customName) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
