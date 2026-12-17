/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/** Spatial 64x64-block grid over ChunkMap tracked entities using bijective Fibonacci-mixed cell
 * keys so ChunkMap.move, ChunkMap.tick, nearest-player queries, spawning checks, and block-update
 * navigation notifications stay O(local) with zero ConcurrentHashMap tree-bucket collisions. */
public final class SpatialTrackerGrid {

    private static final int CELL_SHIFT = 6;
    private static final int CELL_SIZE = 1 << CELL_SHIFT;
    private static final int PLAYER_CELL_SHIFT = 7;
    private static final int PLAYER_CELL_SIZE = 1 << PLAYER_CELL_SHIFT;
    private static final int SECTION_TO_CELL_SHIFT = CELL_SHIFT - 4;
    private static final int NORMAL_RANGE_LIMIT = 256;
    private static final long FIBONACCI_MIX = 0x9E3779B97F4A7C15L;

    private record Entry(Entity entity, ChunkMap.TrackedEntity tracker, long cellKey,
                         long playerCellKey, int scaledRange, boolean global) {
    }

    /** Bridge implemented by ChunkMap mixin to expose its spatial grid and live ticking holders. */
    public interface SpatialTrackerBridge {
        SpatialTrackerGrid prts$trackerGrid();

        Iterable<net.minecraft.server.level.ChunkHolder> prts$tickingHolders();

        default net.minecraft.server.level.ChunkHolder[] prts$tickingHoldersArray() {
            return null;
        }

        default boolean prts$anyPlayerCloseForSpawning(net.minecraft.world.level.ChunkPos pos) {
            return true;
        }

        default java.util.List<net.minecraft.server.level.ServerPlayer> prts$playersCloseForSpawning(
                net.minecraft.world.level.ChunkPos pos) {
            return null;
        }

        default java.util.concurrent.CompletableFuture<Void> prts$startParallelTrackingAsync() {
            return null;
        }

        default void prts$finishParallelTracking() {
        }

        default void prts$enqueueDirtyHolder(net.minecraft.server.level.ChunkHolder holder) {
        }

        default java.util.concurrent.ConcurrentLinkedQueue<net.minecraft.server.level.ChunkHolder> prts$dirtyBroadcastHolders() {
            return null;
        }
    }

    /** Bridge implemented by TrackedEntity mixin to expose tracking fields without reflection. */
    public interface TrackedEntityBridge {
        Entity prts$entity();

        SectionPos prts$lastSectionPos();

        void prts$setLastSectionPos(SectionPos pos);

        net.minecraft.server.level.ServerEntity prts$serverEntity();

        java.util.Set<net.minecraft.server.network.ServerPlayerConnection> prts$seenBy();
    }

    /** Bridge on ServerEntity exposing whether lastPassengers still holds a recently dismounted entity. */
    public interface ServerEntityPassengerBridge {
        boolean prts$hasLastPassengers();
    }

    private static final class MoveStamp {
        long tick;
        double x;
        double z;

        MoveStamp(long tick, double x, double z) {
            this.tick = tick;
            this.x = x;
            this.z = z;
        }
    }

    /** Records that a player moved; consumed by parallel ChunkMap.tick() when displacement crosses threshold. */
    public void markPlayerMoved(ServerPlayer player) {
        if (player == null) {
            return;
        }
        int id = player.getId();
        MoveStamp stamp = moveStamps.get(id);
        if (stamp == null) {
            moveStamps.put(id, new MoveStamp(Long.MIN_VALUE, player.getX(), player.getZ()));
        }
    }

    /** Returns true if player moved at least distSqThreshold since the last parallel tracker refresh. */
    public boolean consumePlayerMoved(ServerPlayer player, long gameTime, double distSqThreshold) {
        if (player == null) {
            return false;
        }
        int id = player.getId();
        MoveStamp stamp = moveStamps.get(id);
        double px = player.getX();
        double pz = player.getZ();
        if (stamp == null) {
            moveStamps.put(id, new MoveStamp(gameTime, px, pz));
            return true;
        }
        if (stamp.tick == Long.MIN_VALUE) {
            stamp.tick = gameTime;
            stamp.x = px;
            stamp.z = pz;
            return true;
        }
        double dx = px - stamp.x;
        double dz = pz - stamp.z;
        if (dx * dx + dz * dz >= distSqThreshold || (gameTime - stamp.tick) >= 12L) {
            stamp.tick = gameTime;
            stamp.x = px;
            stamp.z = pz;
            return true;
        }
        return false;
    }

    private final ConcurrentLongObjectMap<CopyOnWriteArrayList<ChunkMap.TrackedEntity>> cells =
        new ConcurrentLongObjectMap<>();
    private final ConcurrentLongObjectMap<CopyOnWriteArrayList<ServerPlayer>> playerCells =
        new ConcurrentLongObjectMap<>();
    private final ConcurrentHashMap<Integer, Entry> byId = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ChunkMap.TrackedEntity> globalTrackers =
        new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ServerPlayer> globalPlayers = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<Integer, MoveStamp> moveStamps = new ConcurrentHashMap<>();

    /** Registers or refreshes one tracked entity in its 64x64 cell and global fallback if needed. */
    public void add(Entity entity, ChunkMap.TrackedEntity tracker, int scaledRange,
                    int serverViewDistance) {
        if (entity == null || tracker == null) {
            return;
        }
        long key = cellKey(entity);
        long pKey = playerCellKey(entity);
        boolean global = isGlobal(entity, scaledRange, serverViewDistance);
        Entry prev = byId.put(entity.getId(), new Entry(entity, tracker, key, pKey, scaledRange, global));
        if (prev != null) {
            removeFromCell(prev.cellKey, prev.playerCellKey, prev.tracker, prev.entity);
            if (prev.global) {
                globalTrackers.remove(prev.tracker);
                if (prev.entity instanceof ServerPlayer p) {
                    globalPlayers.remove(p);
                }
            }
        }
        cells.computeIfAbsent(key, CopyOnWriteArrayList::new).add(tracker);
        if (entity instanceof ServerPlayer player) {
            playerCells.computeIfAbsent(pKey, CopyOnWriteArrayList::new).add(player);
        }
        if (global) {
            globalTrackers.add(tracker);
            if (entity instanceof ServerPlayer player) {
                globalPlayers.add(player);
            }
        }
    }

    /** Removes one tracked entity from its cell and global sets. */
    public void remove(int entityId) {
        moveStamps.remove(entityId);
        Entry prev = byId.remove(entityId);
        if (prev == null) {
            return;
        }
        removeFromCell(prev.cellKey, prev.playerCellKey, prev.tracker, prev.entity);
        if (prev.global) {
            globalTrackers.remove(prev.tracker);
            if (prev.entity instanceof ServerPlayer player) {
                globalPlayers.remove(player);
            }
        }
    }

    /** Updates one entity's grid cell and vehicle/global membership after movement. */
    public void syncEntity(Entity entity, int serverViewDistance) {
        if (entity == null) {
            return;
        }
        Entry cur = byId.get(entity.getId());
        if (cur == null) {
            return;
        }
        long newKey = cellKey(entity);
        long newPKey = playerCellKey(entity);
        boolean nowGlobal = cur.global || isGlobal(entity, cur.scaledRange, serverViewDistance);
        if (newKey == cur.cellKey && newPKey == cur.playerCellKey && nowGlobal == cur.global) {
            return;
        }
        if (newKey != cur.cellKey || newPKey != cur.playerCellKey) {
            removeFromCell(cur.cellKey, cur.playerCellKey, cur.tracker, entity);
            cells.computeIfAbsent(newKey, CopyOnWriteArrayList::new).add(cur.tracker);
            if (entity instanceof ServerPlayer player) {
                playerCells.computeIfAbsent(newPKey, CopyOnWriteArrayList::new).add(player);
            }
        }
        if (nowGlobal && !cur.global) {
            globalTrackers.add(cur.tracker);
            if (entity instanceof ServerPlayer player) {
                globalPlayers.add(player);
            }
        }
        byId.put(entity.getId(), new Entry(entity, cur.tracker, newKey, newPKey, cur.scaledRange, nowGlobal));
    }

    /** Reconciles grid cells for all tracked entities that crossed a 64-block cell boundary. */
    public void syncAll(int serverViewDistance) {
        for (Entry cur : byId.values()) {
            Entity entity = cur.entity;
            long newKey = cellKey(entity);
            boolean nowGlobal = cur.global || isGlobal(entity, cur.scaledRange, serverViewDistance);
            if (newKey != cur.cellKey || nowGlobal != cur.global) {
                syncEntity(entity, serverViewDistance);
            }
        }
    }

    /** Collects tracked entities within the view-bounded local cells (plus prior cells and globals). */
    public ObjectCollection<ChunkMap.TrackedEntity> collectNear(ServerPlayer player,
                                                                SectionPos lastSectionPos,
                                                                ChunkMap.TrackedEntity selfTracker,
                                                                int serverViewDistance) {
        syncEntity(player, serverViewDistance);
        int r = cellRadiusForView(serverViewDistance);
        int nx = Mth.floor(player.getX()) >> CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> SECTION_TO_CELL_SHIFT);
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> SECTION_TO_CELL_SHIFT);
        ObjectArrayList<ChunkMap.TrackedEntity> result = new ObjectArrayList<>(32);
        boolean sawSelf = false;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket =
                    cells.get(mixCell(nx + dx, nz + dz));
                if (bucket != null) {
                    for (ChunkMap.TrackedEntity te : bucket) {
                        if (te == selfTracker) {
                            sawSelf = true;
                        }
                        result.add(te);
                    }
                }
            }
        }
        if (ox != nx || oz != nz) {
            for (int dx = -r; dx <= r; dx++) {
                int cx = ox + dx;
                for (int dz = -r; dz <= r; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= r && Math.abs(cz - nz) <= r) {
                        continue;
                    }
                    CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket =
                        cells.get(mixCell(cx, cz));
                    if (bucket != null) {
                        for (ChunkMap.TrackedEntity te : bucket) {
                            if (te == selfTracker) {
                                sawSelf = true;
                            }
                            result.add(te);
                        }
                    }
                }
            }
        }
        if (!globalTrackers.isEmpty()) {
            for (ChunkMap.TrackedEntity te : globalTrackers) {
                if (te == selfTracker) {
                    if (sawSelf) {
                        continue;
                    }
                    sawSelf = true;
                }
                result.add(te);
            }
        }
        if (!sawSelf && selfTracker != null) {
            result.add(selfTracker);
        }
        return result;
    }

    /** Collects players within the view-bounded local cells (plus prior cells and globals). */
    public List<ServerPlayer> collectNearPlayers(ServerPlayer player, SectionPos lastSectionPos) {
        return collectNearPlayers(player, lastSectionPos, 8);
    }

    /** Collects players within the view-bounded local 128-block cells for a given serverViewDistance. */
    public List<ServerPlayer> collectNearPlayers(ServerPlayer player, SectionPos lastSectionPos,
                                                 int serverViewDistance) {
        int r = playerCellRadiusForBlocks(Math.min(NORMAL_RANGE_LIMIT, Math.max(2, serverViewDistance) * 16));
        int nx = Mth.floor(player.getX()) >> PLAYER_CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> PLAYER_CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> (PLAYER_CELL_SHIFT - 4));
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> (PLAYER_CELL_SHIFT - 4));
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(nx + dx, nz + dz));
                if (bucket != null) {
                    result.addAll(bucket);
                }
            }
        }
        if (ox != nx || oz != nz) {
            for (int dx = -r; dx <= r; dx++) {
                int cx = ox + dx;
                for (int dz = -r; dz <= r; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= r && Math.abs(cz - nz) <= r) {
                        continue;
                    }
                    CopyOnWriteArrayList<ServerPlayer> bucket =
                        playerCells.get(mixCell(cx, cz));
                    if (bucket != null) {
                        result.addAll(bucket);
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer p : globalPlayers) {
                if (!result.contains(p)) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    /** Collects players within 128 blocks of one block position (plus globals). */
    public List<ServerPlayer> collectNearPlayersAt(int blockX, int blockZ) {
        return collectNearPlayersAt(blockX, blockZ, 128);
    }

    /** Collects players within maxDistanceBlocks of one block position using 128-block cells. */
    public List<ServerPlayer> collectNearPlayersAt(int blockX, int blockZ, int maxDistanceBlocks) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket != null) {
                    result.addAll(bucket);
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer p : globalPlayers) {
                if (!result.contains(p)) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    /** Zero-allocation predicate check over players within maxDistanceBlocks of (blockX, blockZ). */
    public boolean anyNearPlayerMatching(int blockX, int blockZ, int maxDistanceBlocks,
                                         Predicate<ServerPlayer> predicate) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        // Probe center cell first, then expanding Chebyshev rings so nearby players hit immediately.
        CopyOnWriteArrayList<ServerPlayer> center = playerCells.get(mixCell(cx, cz));
        if (center != null) {
            for (ServerPlayer player : center) {
                if (predicate.test(player)) {
                    return true;
                }
            }
        }
        for (int ring = 1; ring <= r; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                CopyOnWriteArrayList<ServerPlayer> top = playerCells.get(mixCell(cx + dx, cz - ring));
                if (top != null) {
                    for (ServerPlayer player : top) {
                        if (predicate.test(player)) {
                            return true;
                        }
                    }
                }
                CopyOnWriteArrayList<ServerPlayer> bot = playerCells.get(mixCell(cx + dx, cz + ring));
                if (bot != null) {
                    for (ServerPlayer player : bot) {
                        if (predicate.test(player)) {
                            return true;
                        }
                    }
                }
            }
            for (int dz = -ring + 1; dz <= ring - 1; dz++) {
                CopyOnWriteArrayList<ServerPlayer> left = playerCells.get(mixCell(cx - ring, cz + dz));
                if (left != null) {
                    for (ServerPlayer player : left) {
                        if (predicate.test(player)) {
                            return true;
                        }
                    }
                }
                CopyOnWriteArrayList<ServerPlayer> right = playerCells.get(mixCell(cx + ring, cz + dz));
                if (right != null) {
                    for (ServerPlayer player : right) {
                        if (predicate.test(player)) {
                            return true;
                        }
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer p : globalPlayers) {
                if (predicate.test(p)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Zero-allocation callback scan over players within maxDistanceBlocks of (blockX, blockZ). */
    public void forEachNearPlayerAt(int blockX, int blockZ, int maxDistanceBlocks,
                                    java.util.function.Consumer<ServerPlayer> consumer) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket != null) {
                    for (ServerPlayer player : bucket) {
                        consumer.accept(player);
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer p : globalPlayers) {
                int px = Mth.floor(p.getX()) >> PLAYER_CELL_SHIFT;
                int pz = Mth.floor(p.getZ()) >> PLAYER_CELL_SHIFT;
                if (Math.abs(px - cx) > r || Math.abs(pz - cz) > r) {
                    consumer.accept(p);
                }
            }
        }
    }

    /** Zero-allocation in-place nearest-player scan over 128-block playerCells within searchBlocks. */
    @Nullable
    public ServerPlayer findNearestPlayer(double x, double y, double z, double maxDistance,
                                          int searchBlocks, @Nullable Predicate<Entity> predicate) {
        int r = playerCellRadiusForBlocks(searchBlocks);
        int cx = Mth.floor(x) >> PLAYER_CELL_SHIFT;
        int cz = Mth.floor(z) >> PLAYER_CELL_SHIFT;
        double limitSq = maxDistance >= 0.0D ? maxDistance * maxDistance : -1.0D;
        double bestDistSq = -1.0D;
        ServerPlayer nearest = null;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                for (ServerPlayer player : bucket) {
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
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer player : globalPlayers) {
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
        }
        return nearest;
    }

    /** Zero-allocation callback for every non-spectator player within spawning range (< 128 blocks)
     * of the packed chunk coordinate, matching vanilla ChunkMap.playerIsCloseEnoughForSpawning. */
    public void forEachNearPlayerCloseForSpawning(long chunkPosLong, java.util.function.Consumer<ServerPlayer> action) {
        int midX = (net.minecraft.world.level.ChunkPos.getX(chunkPosLong) << 4) + 8;
        int midZ = (net.minecraft.world.level.ChunkPos.getZ(chunkPosLong) << 4) + 8;
        double mx = midX;
        double mz = midZ;
        int r = playerCellRadiusForBlocks(128);
        int cx = midX >> PLAYER_CELL_SHIFT;
        int cz = midZ >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                for (ServerPlayer player : bucket) {
                    if (!player.isSpectator()) {
                        double pdx = mx - player.getX();
                        double pdz = mz - player.getZ();
                        if (pdx * pdx + pdz * pdz < 16384.0D) {
                            action.accept(player);
                        }
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer player : globalPlayers) {
                if (!player.isSpectator()) {
                    double pdx = mx - player.getX();
                    double pdz = mz - player.getZ();
                    if (pdx * pdx + pdz * pdz < 16384.0D) {
                        action.accept(player);
                    }
                }
            }
        }
    }

    /** Zero-allocation check matching vanilla ChunkMap.playerIsCloseEnoughForSpawning (< 128 blocks). */
    public boolean anyNearPlayerCloseForSpawning(net.minecraft.world.level.ChunkPos chunkPos) {
        double midX = chunkPos.getMiddleBlockX();
        double midZ = chunkPos.getMiddleBlockZ();
        int r = playerCellRadiusForBlocks(128);
        int cx = chunkPos.getMiddleBlockX() >> PLAYER_CELL_SHIFT;
        int cz = chunkPos.getMiddleBlockZ() >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                for (ServerPlayer player : bucket) {
                    if (!player.isSpectator()) {
                        double pdx = midX - player.getX();
                        double pdz = midZ - player.getZ();
                        if (pdx * pdx + pdz * pdz < 16384.0D) {
                            return true;
                        }
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer player : globalPlayers) {
                if (!player.isSpectator()) {
                    double pdx = midX - player.getX();
                    double pdz = midZ - player.getZ();
                    if (pdx * pdx + pdz * pdz < 16384.0D) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Zero-allocation check for any alive non-spectator player within distance blocks. */
    public boolean hasNearbyAlivePlayer(double x, double y, double z, double distance) {
        int r = playerCellRadiusForBlocks((int) Math.ceil(Math.max(1.0D, distance)));
        int cx = Mth.floor(x) >> PLAYER_CELL_SHIFT;
        int cz = Mth.floor(z) >> PLAYER_CELL_SHIFT;
        double limitSq = distance >= 0.0D ? distance * distance : -1.0D;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                for (ServerPlayer player : bucket) {
                    if (EntitySelector.NO_SPECTATORS.test(player)
                        && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(player)
                        && (limitSq < 0.0D || player.distanceToSqr(x, y, z) < limitSq)) {
                        return true;
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            for (ServerPlayer player : globalPlayers) {
                if (EntitySelector.NO_SPECTATORS.test(player)
                    && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(player)
                    && (limitSq < 0.0D || player.distanceToSqr(x, y, z) < limitSq)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Collects tracked Mobs within radiusBlocks around one block position for local path invalidation. */
    public List<Mob> collectNearMobsAt(int blockX, int blockZ, int radiusBlocks) {
        int r = cellRadiusForBlocks(radiusBlocks);
        int cx = blockX >> CELL_SHIFT;
        int cz = blockZ >> CELL_SHIFT;
        List<Mob> result = new ArrayList<>(16);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket =
                    cells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                for (ChunkMap.TrackedEntity te : bucket) {
                    if ((Object) te instanceof TrackedEntityBridge bridge
                        && bridge.prts$entity() instanceof Mob mob) {
                        result.add(mob);
                    }
                }
            }
        }
        if (!globalTrackers.isEmpty()) {
            for (ChunkMap.TrackedEntity te : globalTrackers) {
                if ((Object) te instanceof TrackedEntityBridge bridge
                    && bridge.prts$entity() instanceof Mob mob && !result.contains(mob)) {
                    result.add(mob);
                }
            }
        }
        return result;
    }

    /** Returns true when a sub-4-block move within the same 16-block section can safely coalesce
     * its redundant entity-map tracker scan; refreshes immediately on section crossings, >=4 block
     * displacement, or every 4 ticks. */
    public boolean shouldCoalesceMove(ServerPlayer player, long gameTime, SectionPos lastSectionPos) {
        if (lastSectionPos == null
            || (player.getBlockX() >> 4) != lastSectionPos.x()
            || (player.getBlockY() >> 4) != lastSectionPos.y()
            || (player.getBlockZ() >> 4) != lastSectionPos.z()) {
            moveStamps.put(player.getId(), new MoveStamp(gameTime, player.getX(), player.getZ()));
            return false;
        }
        MoveStamp stamp = moveStamps.get(player.getId());
        if (stamp != null && gameTime >= stamp.tick && (gameTime - stamp.tick) < 12L) {
            double dx = player.getX() - stamp.x;
            double dz = player.getZ() - stamp.z;
            if (dx * dx + dz * dz < 16.0D) {
                return true;
            }
            stamp.tick = gameTime;
            stamp.x = player.getX();
            stamp.z = player.getZ();
            return false;
        }
        if (stamp == null) {
            moveStamps.put(player.getId(), new MoveStamp(gameTime, player.getX(), player.getZ()));
        } else {
            stamp.tick = gameTime;
            stamp.x = player.getX();
            stamp.z = player.getZ();
        }
        return false;
    }

    private void removeFromCell(long key, long pKey, ChunkMap.TrackedEntity tracker, Entity entity) {
        CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket = cells.get(key);
        if (bucket != null) {
            bucket.remove(tracker);
            if (bucket.isEmpty()) {
                cells.remove(key, bucket);
            }
        }
        if (entity instanceof ServerPlayer player) {
            CopyOnWriteArrayList<ServerPlayer> pb = playerCells.get(pKey);
            if (pb != null) {
                pb.remove(player);
                if (pb.isEmpty()) {
                    playerCells.remove(pKey, pb);
                }
            }
        }
    }

    private static int cellRadiusForView(int serverViewDistance) {
        int blocks = Math.min(NORMAL_RANGE_LIMIT, Math.max(2, serverViewDistance) * 16);
        return cellRadiusForBlocks(blocks);
    }

    private static int cellRadiusForBlocks(int blocks) {
        int clamped = Math.max(CELL_SIZE, Math.min(NORMAL_RANGE_LIMIT, blocks));
        return (clamped + CELL_SIZE - 1) >> CELL_SHIFT;
    }

    private static int playerCellRadiusForBlocks(int blocks) {
        int clamped = Math.max(PLAYER_CELL_SIZE, Math.min(NORMAL_RANGE_LIMIT, blocks));
        return (clamped + PLAYER_CELL_SIZE - 1) >> PLAYER_CELL_SHIFT;
    }

    private static boolean isGlobal(Entity entity, int scaledRange, int serverViewDistance) {
        int viewCap = Math.max(2, serverViewDistance) * 16;
        return Math.min(scaledRange, viewCap) > NORMAL_RANGE_LIMIT || entity.isVehicle();
    }

    private static long mixCell(int cx, int cz) {
        return ChunkPos.asLong(cx, cz) * FIBONACCI_MIX;
    }

    private static long cellKey(Entity entity) {
        return mixCell(Mth.floor(entity.getX()) >> CELL_SHIFT,
            Mth.floor(entity.getZ()) >> CELL_SHIFT);
    }

    private static long playerCellKey(Entity entity) {
        return mixCell(Mth.floor(entity.getX()) >> PLAYER_CELL_SHIFT,
            Mth.floor(entity.getZ()) >> PLAYER_CELL_SHIFT);
    }

    /** Per-tick primitive 64x64 spatial index over players that moved this tick, turning
     * ChunkMap's O(entities * movedPlayers) tracking scan into O(local) L1-resident probes. */
    public static final class MovedPlayerGrid {
        private final ServerPlayer[] players;
        private final int[] bx;
        private final int[] bz;
        private final int count;
        private final long[] cellKeys;
        private final int[] cellHead;
        private final int[] nextIdx;
        private final int cellMask;
        private final int[] idKeys;
        private final int[] idToIdx;
        private final int idMask;

        private MovedPlayerGrid(ServerPlayer[] players, int[] bx, int[] bz, int count) {
            this.players = players;
            this.bx = bx;
            this.bz = bz;
            this.count = count;
            int cap = Integer.highestOneBit(Math.max(16, count * 2)) << 1;
            int mask = cap - 1;
            this.cellMask = mask;
            this.cellKeys = new long[cap];
            this.cellHead = new int[cap];
            this.nextIdx = new int[count];
            this.idMask = mask;
            this.idKeys = new int[cap];
            this.idToIdx = new int[cap];
            for (int m = 0; m < count; m++) {
                long ck = ChunkPos.asLong(bx[m] >> CELL_SHIFT, bz[m] >> CELL_SHIFT);
                int slot = ((int) (ck * FIBONACCI_MIX >>> 32)) & mask;
                while (cellHead[slot] != 0 && cellKeys[slot] != ck) {
                    slot = (slot + 1) & mask;
                }
                if (cellHead[slot] == 0) {
                    cellKeys[slot] = ck;
                }
                nextIdx[m] = cellHead[slot];
                cellHead[slot] = m + 1;

                int pid = players[m].getId();
                int islot = ((pid * 0x9E3779B9) >>> 16) & mask;
                while (idToIdx[islot] != 0 && idKeys[islot] != pid) {
                    islot = (islot + 1) & mask;
                }
                idKeys[islot] = pid;
                idToIdx[islot] = m + 1;
            }
        }

        public static MovedPlayerGrid build(ServerPlayer[] players, int[] bx, int[] bz, int count) {
            return count >= 8 ? new MovedPlayerGrid(players, bx, bz, count) : null;
        }

        private int movedIndexOf(int playerId) {
            int slot = ((playerId * 0x9E3779B9) >>> 16) & idMask;
            while (true) {
                int entry = idToIdx[slot];
                if (entry == 0) {
                    return -1;
                }
                if (idKeys[slot] == playerId) {
                    return entry - 1;
                }
                slot = (slot + 1) & idMask;
            }
        }

        /** Invokes tracker.updatePlayer for every moved player within checkRange or already in seen,
         * matching the exact set of pairs of a full movedArr scan without CME on seen removal. */
        public void updateTracker(ChunkMap.TrackedEntity tracker, Entity entity, int ex, int ez,
                                  int checkRange,
                                  java.util.Set<net.minecraft.server.network.ServerPlayerConnection> seen,
                                  ServerPlayer[] outBuf) {
            int minCx = (ex - checkRange) >> CELL_SHIFT;
            int maxCx = (ex + checkRange) >> CELL_SHIFT;
            int minCz = (ez - checkRange) >> CELL_SHIFT;
            int maxCz = (ez + checkRange) >> CELL_SHIFT;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    long ck = ChunkPos.asLong(cx, cz);
                    int slot = ((int) (ck * FIBONACCI_MIX >>> 32)) & cellMask;
                    int head;
                    while ((head = cellHead[slot]) != 0) {
                        if (cellKeys[slot] == ck) {
                            for (int cur = head; cur != 0; cur = nextIdx[cur - 1]) {
                                int m = cur - 1;
                                ServerPlayer mp = players[m];
                                if (mp != entity
                                    && Math.abs(bx[m] - ex) <= checkRange
                                    && Math.abs(bz[m] - ez) <= checkRange) {
                                    tracker.updatePlayer(mp);
                                }
                            }
                            break;
                        }
                        slot = (slot + 1) & cellMask;
                    }
                }
            }
            if (seen == null || seen.isEmpty()) {
                return;
            }
            int outCount = 0;
            List<ServerPlayer> overflow = null;
            for (net.minecraft.server.network.ServerPlayerConnection conn : seen) {
                ServerPlayer sp = conn.getPlayer();
                if (sp == entity) {
                    continue;
                }
                int m = movedIndexOf(sp.getId());
                if (m >= 0 && (Math.abs(bx[m] - ex) > checkRange || Math.abs(bz[m] - ez) > checkRange)) {
                    if (outCount < outBuf.length) {
                        outBuf[outCount++] = sp;
                    } else {
                        if (overflow == null) {
                            overflow = new ArrayList<>(4);
                        }
                        overflow.add(sp);
                    }
                }
            }
            for (int i = 0; i < outCount; i++) {
                ServerPlayer sp = outBuf[i];
                outBuf[i] = null;
                tracker.updatePlayer(sp);
            }
            if (overflow != null) {
                for (int i = 0, on = overflow.size(); i < on; i++) {
                    tracker.updatePlayer(overflow.get(i));
                }
            }
        }
    }
}
