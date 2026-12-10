/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.World.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.World.class, remap = false)
public interface PaperWorldApiMixin {

    public default boolean isVoidDamageEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setVoidDamageEnabled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default float getVoidDamageAmount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setVoidDamageAmount(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getVoidDamageMinBuildHeightOffset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setVoidDamageMinBuildHeightOffset(double arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getEntityCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTileEntityCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getTickableTileEntityCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getChunkCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getPlayerCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasStructureAt(
            io.papermc.paper.math.Position arg0, org.bukkit.generator.structure.Structure arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isPositionLoaded(io.papermc.paper.math.Position arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.block.Block getBlockAtKey(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location getLocationAtKey(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Chunk getChunkAt(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Chunk getChunkAt(long arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isChunkGenerated(long arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location findLightningRod(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location findLightningTarget(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1, double arg2, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.LivingEntity> getNearbyLivingEntities(
            org.bukkit.Location arg0, double arg1, double arg2, double arg3, java.util.function.Predicate<? super org.bukkit.entity.LivingEntity> arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1, java.util.function.Predicate<? super org.bukkit.entity.Player> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1, double arg2, java.util.function.Predicate<? super org.bukkit.entity.Player> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.entity.Player> getNearbyPlayers(
            org.bukkit.Location arg0, double arg1, double arg2, double arg3, java.util.function.Predicate<? super org.bukkit.entity.Player> arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, org.bukkit.Location arg1, double arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, org.bukkit.Location arg1, double arg2, double arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, org.bukkit.Location arg1, double arg2, double arg3, double arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, org.bukkit.Location arg1, double arg2, java.util.function.Predicate<? super T> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends T> arg0, org.bukkit.Location arg1, double arg2, double arg3, java.util.function.Predicate<? super T> arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T extends org.bukkit.entity.Entity> java.util.Collection<T> getNearbyEntitiesByType(
            java.lang.Class<? extends org.bukkit.entity.Entity> arg0, org.bukkit.Location arg1, double arg2, double arg3, double arg4, java.util.function.Predicate<? super T> arg5) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(int arg0, int arg1, org.bukkit.World.ChunkLoadCallback arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(org.bukkit.Location arg0, org.bukkit.World.ChunkLoadCallback arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(org.bukkit.block.Block arg0, org.bukkit.World.ChunkLoadCallback arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            int arg0, int arg1, java.util.function.Consumer<? super org.bukkit.Chunk> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            int arg0, int arg1, boolean arg2, java.util.function.Consumer<? super org.bukkit.Chunk> arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            org.bukkit.Location arg0, java.util.function.Consumer<? super org.bukkit.Chunk> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            org.bukkit.Location arg0, boolean arg1, java.util.function.Consumer<? super org.bukkit.Chunk> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            org.bukkit.block.Block arg0, java.util.function.Consumer<? super org.bukkit.Chunk> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void getChunkAtAsync(
            org.bukkit.block.Block arg0, boolean arg1, java.util.function.Consumer<? super org.bukkit.Chunk> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(
            org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(
            org.bukkit.block.Block arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(
            org.bukkit.block.Block arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsyncUrgently(
            org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsyncUrgently(
            org.bukkit.Location arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsyncUrgently(
            org.bukkit.block.Block arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsyncUrgently(
            org.bukkit.block.Block arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsyncUrgently(
            int arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.concurrent.CompletableFuture<org.bukkit.Chunk> getChunkAtAsync(
            int arg0, int arg1, boolean arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.Iterable<? extends net.kyori.adventure.audience.Audience> audiences() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.entity.Entity getEntity(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.RayTraceResult rayTraceEntities(
            io.papermc.paper.math.Position arg0, org.bukkit.util.Vector arg1, double arg2, double arg3, java.util.function.Predicate<? super org.bukkit.entity.Entity> arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.RayTraceResult rayTraceBlocks(
            io.papermc.paper.math.Position arg0, org.bukkit.util.Vector arg1, double arg2, org.bukkit.FluidCollisionMode arg3, boolean arg4, java.util.function.Predicate<? super org.bukkit.block.Block> arg5) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.util.RayTraceResult rayTrace(
            io.papermc.paper.math.Position arg0, org.bukkit.util.Vector arg1, double arg2, org.bukkit.FluidCollisionMode arg3, boolean arg4, double arg5, java.util.function.Predicate<? super org.bukkit.entity.Entity> arg6, java.util.function.Predicate<? super org.bukkit.block.Block> arg7) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isDayTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(
            org.bukkit.entity.Entity arg0, org.bukkit.Location arg1, float arg2, boolean arg3, boolean arg4, boolean arg5) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(
            org.bukkit.entity.Entity arg0, org.bukkit.Location arg1, float arg2, boolean arg3, boolean arg4) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(
            org.bukkit.entity.Entity arg0, org.bukkit.Location arg1, float arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(org.bukkit.entity.Entity arg0, org.bukkit.Location arg1, float arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1, boolean arg2, boolean arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1, boolean arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean createExplosion(org.bukkit.entity.Entity arg0, float arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T> void spawnParticle(
            org.bukkit.Particle arg0, java.util.List<org.bukkit.entity.Player> arg1, org.bukkit.entity.Player arg2, double arg3, double arg4, double arg5, int arg6, double arg7, double arg8, double arg9, double arg10, T arg11) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <T> void spawnParticle(
            org.bukkit.Particle arg0, java.util.List<org.bukkit.entity.Player> arg1, org.bukkit.entity.Player arg2, double arg3, double arg4, double arg5, int arg6, double arg7, double arg8, double arg9, double arg10, T arg11, boolean arg12) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location locateNearestBiome(
            org.bukkit.Location arg0, org.bukkit.block.Biome arg1, int arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Location locateNearestBiome(
            org.bukkit.Location arg0, org.bukkit.block.Biome arg1, int arg2, int arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default double getCoordinateScale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean isFixedTime() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Collection<org.bukkit.Material> getInfiniburn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void sendGameEvent(
            org.bukkit.entity.Entity arg0, org.bukkit.GameEvent arg1, org.bukkit.util.Vector arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.Raid getRaid(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSimulationDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getNoTickViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setNoTickViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default int getSendViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setSendViewDistance(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
