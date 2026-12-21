package io.izzel.arclight.common.mod.server.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntities;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.entity.Player;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

public class ArclightModEntity extends CraftEntity {

    public ArclightModEntity(CraftServer server, Entity entity) {
        super(server, entity);
    }

    @Override
    public void broadcastHurtAnimation(Collection<Player> players) {
        PaperEntities.broadcastHurtAnimation(this, players);
    }

    @Override
    public boolean collidesAt(org.bukkit.Location location) {
        return PaperEntities.collidesAt(this, location);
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
    public float getPitch() {
        return PaperEntities.getPitch(this);
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        return PaperEntities.getScheduler(this);
    }

    @Override
    public String getScoreboardEntryName() {
        return PaperEntities.getScoreboardEntryName(this);
    }

    @Override
    public Set<Player> getTrackedPlayers() {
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
    public boolean hasFixedPose() {
        return PaperEntities.hasFixedPose(this);
    }

    @Override
    public boolean hasNoPhysics() {
        return PaperEntities.hasNoPhysics(this);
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
    public void lockFreezeTicks(boolean locked) {
        PaperEntities.lockFreezeTicks(this, locked);
    }

    @Override
    public void setInvisible(boolean invisible) {
        PaperEntities.setInvisible(this, invisible);
    }

    @Override
    public void setNoPhysics(boolean noPhysics) {
        PaperEntities.setNoPhysics(this, noPhysics);
    }

    @Override
    public void setPose(org.bukkit.entity.Pose pose, boolean fixed) {
        PaperEntities.setPose(this, pose, fixed);
    }

    @Override
    public void setSneaking(boolean sneaking) {
        PaperEntities.setSneaking(this, sneaking);
    }

    @Override
    public boolean spawnAt(org.bukkit.Location location, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason) {
        return PaperEntities.spawnAt(this, location, reason);
    }

    @Override
    public net.kyori.adventure.text.Component teamDisplayName() {
        return PaperEntities.teamDisplayName(this);
    }

    @Override
    public boolean teleport(
        org.bukkit.Location location,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause cause,
        io.papermc.paper.entity.TeleportFlag... flags
    ) {
        return PaperEntities.teleport(this, location, cause, flags);
    }

    @Override
    public CompletableFuture<Boolean> teleportAsync(
        org.bukkit.Location location,
        org.bukkit.event.player.PlayerTeleportEvent.TeleportCause cause,
        io.papermc.paper.entity.TeleportFlag... flags
    ) {
        return PaperEntities.teleportAsync(this, location, cause);
    }

    @Override
    public boolean wouldCollideUsing(org.bukkit.util.BoundingBox boundingBox) {
        return PaperEntities.wouldCollideUsing(this, boundingBox);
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
