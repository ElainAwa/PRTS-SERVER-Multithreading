/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Entity.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Entity.class, remap = false)
public interface PaperEntityApiMixin {

    public default boolean teleport(org.bukkit.Location arg0, io.papermc.paper.entity.TeleportFlag... arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean teleport(
            org.bukkit.Location arg0, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1, io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
            org.bukkit.Location arg0, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<java.lang.Boolean> teleportAsync(
            org.bukkit.Location arg0, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause arg1, io.papermc.paper.entity.TeleportFlag... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setInvisible(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInvisible() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setNoPhysics(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasNoPhysics() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isFreezeTickingLocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lockFreezeTicks(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isSneaking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSneaking(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPose(org.bukkit.entity.Pose arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPose(org.bukkit.entity.Pose arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasFixedPose() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component teamDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.event.HoverEvent<net.kyori.adventure.text.event.HoverEvent.ShowEntity> asHoverEvent(
            java.util.function.UnaryOperator<net.kyori.adventure.text.event.HoverEvent.ShowEntity> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getOrigin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean fromMobSpawner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Chunk getChunk() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason getEntitySpawnReason() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isUnderWater() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInWaterOrRain() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInWaterOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInWaterOrRainOrBubbleColumn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInLava() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isTicking() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.entity.Player> getTrackedPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean spawnAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean spawnAt(
            org.bukkit.Location arg0, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isInPowderedSnow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getX() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getY() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getZ() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getPitch() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean collidesAt(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean wouldCollideUsing(org.bukkit.util.BoundingBox arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getScoreboardEntryName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void broadcastHurtAnimation(java.util.Collection<org.bukkit.entity.Player> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
