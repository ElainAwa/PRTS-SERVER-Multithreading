/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Predicate;

/** Zero-allocation spatial nearest-player and nearby-alive-player queries over SpatialTrackerGrid's
 * 64-block cells with a 192-block safe radius (covering deep caves without global fallback) and
 * automatic global fallback for exact vanilla semantics beyond 192 blocks. */
@Mixin(ServerLevel.class)
public abstract class PrtsSpatialNearestPlayerMixin {

    @Shadow
    public abstract ServerChunkCache getChunkSource();

    @Shadow
    public abstract List<ServerPlayer> players();

    private static final double FAST_RADIUS = 128.0D;
    private static final double FAST_RADIUS_SQ = FAST_RADIUS * FAST_RADIUS;
    private static final double GRID_SAFE_RADIUS = 256.0D;
    private static final double GRID_SAFE_RADIUS_SQ = GRID_SAFE_RADIUS * GRID_SAFE_RADIUS;

    @Nullable
    public Player getNearestPlayer(double x, double y, double z, double maxDistance,
                                   @Nullable Predicate<Entity> predicate) {
        List<ServerPlayer> allPlayers = this.players();
        if (!KernelSettings.entityOrChunkParallelFast() || allPlayers.size() <= 16
            || !((Object) this.getChunkSource().chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge)) {
            return prts$scanNearest(allPlayers, x, y, z, maxDistance, predicate);
        }
        SpatialTrackerGrid grid = bridge.prts$trackerGrid();
        if (maxDistance >= 0.0D && maxDistance <= FAST_RADIUS) {
            return grid.findNearestPlayer(x, y, z, maxDistance, 128, predicate);
        }
        Player best = grid.findNearestPlayer(x, y, z, maxDistance, 128, predicate);
        if (best != null && best.distanceToSqr(x, y, z) <= FAST_RADIUS_SQ) {
            return best;
        }
        if (maxDistance >= 0.0D && maxDistance <= GRID_SAFE_RADIUS) {
            return grid.findNearestPlayer(x, y, z, maxDistance, 256, predicate);
        }
        best = grid.findNearestPlayer(x, y, z, maxDistance, 256, predicate);
        if (best != null && best.distanceToSqr(x, y, z) <= GRID_SAFE_RADIUS_SQ) {
            return best;
        }
        return prts$scanNearest(allPlayers, x, y, z, maxDistance, predicate);
    }

    public boolean hasNearbyAlivePlayer(double x, double y, double z, double distance) {
        List<ServerPlayer> allPlayers = this.players();
        if (!KernelSettings.entityOrChunkParallelFast() || allPlayers.size() <= 16
            || distance > GRID_SAFE_RADIUS
            || !((Object) this.getChunkSource().chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge)) {
            return prts$hasNearby(allPlayers, x, y, z, distance);
        }
        return bridge.prts$trackerGrid().hasNearbyAlivePlayer(x, y, z, distance);
    }

    private static Player prts$scanNearest(List<ServerPlayer> candidates, double x, double y,
                                           double z, double maxDistance,
                                           @Nullable Predicate<Entity> predicate) {
        double bestDistSq = -1.0D;
        double limitSq = maxDistance >= 0.0D ? maxDistance * maxDistance : -1.0D;
        Player nearest = null;
        for (int i = 0, n = candidates.size(); i < n; i++) {
            ServerPlayer player = candidates.get(i);
            if (predicate != null && !predicate.test(player)) {
                continue;
            }
            double distSq = player.distanceToSqr(x, y, z);
            if ((limitSq < 0.0D || distSq < limitSq)
                && (bestDistSq == -1.0D || distSq < bestDistSq)) {
                bestDistSq = distSq;
                nearest = player;
            }
        }
        return nearest;
    }

    private static boolean prts$hasNearby(List<ServerPlayer> candidates, double x, double y,
                                          double z, double distance) {
        double limitSq = distance >= 0.0D ? distance * distance : -1.0D;
        for (int i = 0, n = candidates.size(); i < n; i++) {
            ServerPlayer player = candidates.get(i);
            if (EntitySelector.NO_SPECTATORS.test(player)
                && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(player)) {
                double distSq = player.distanceToSqr(x, y, z);
                if (limitSq < 0.0D || distSq < limitSq) {
                    return true;
                }
            }
        }
        return false;
    }
}
