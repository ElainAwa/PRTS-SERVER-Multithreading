/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Spatial 256x256-block grid over ChunkMap tracked entities so ChunkMap.move(ServerPlayer) visits
 * only the local 3x3 cells (plus prior cells on teleport and any global/vehicle trackers) instead
 * of scanning every entity and player in the dimension on every movement packet. */
public final class SpatialTrackerGrid {

    private static final int CELL_SHIFT = 8;
    private static final int SECTION_TO_CELL_SHIFT = CELL_SHIFT - 4;
    private static final int NORMAL_RANGE_LIMIT = 1 << CELL_SHIFT;

    private record Entry(Entity entity, ChunkMap.TrackedEntity tracker, long cellKey,
                         int scaledRange, boolean global) {
    }

    /** Bridge implemented by ChunkMap mixin to expose its spatial grid for local broadcasts. */
    public interface SpatialTrackerBridge {
        SpatialTrackerGrid prts$trackerGrid();
    }

    /** Bridge implemented by TrackedEntity mixin to expose its underlying entity without reflection. */
    public interface TrackedEntityBridge {
        Entity prts$entity();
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

    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<ChunkMap.TrackedEntity>> cells =
        new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CopyOnWriteArrayList<ServerPlayer>> playerCells =
        new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Integer, Entry> byId = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ChunkMap.TrackedEntity> globalTrackers =
        new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ServerPlayer> globalPlayers = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<Integer, MoveStamp> moveStamps = new ConcurrentHashMap<>();

    /** Registers or refreshes one tracked entity in its 256x256 cell and global fallback if needed. */
    public void add(Entity entity, ChunkMap.TrackedEntity tracker, int scaledRange,
                    int serverViewDistance) {
        if (entity == null || tracker == null) {
            return;
        }
        long key = cellKey(entity);
        boolean global = isGlobal(entity, scaledRange, serverViewDistance);
        Entry prev = byId.put(entity.getId(), new Entry(entity, tracker, key, scaledRange, global));
        if (prev != null) {
            removeFromCell(prev.cellKey, prev.tracker, prev.entity);
            if (prev.global) {
                globalTrackers.remove(prev.tracker);
                if (prev.entity instanceof ServerPlayer p) {
                    globalPlayers.remove(p);
                }
            }
        }
        cells.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(tracker);
        if (entity instanceof ServerPlayer player) {
            playerCells.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(player);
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
        removeFromCell(prev.cellKey, prev.tracker, prev.entity);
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
        boolean nowGlobal = cur.global || isGlobal(entity, cur.scaledRange, serverViewDistance);
        if (newKey == cur.cellKey && nowGlobal == cur.global) {
            return;
        }
        if (newKey != cur.cellKey) {
            removeFromCell(cur.cellKey, cur.tracker, entity);
            cells.computeIfAbsent(newKey, k -> new CopyOnWriteArrayList<>()).add(cur.tracker);
            if (entity instanceof ServerPlayer player) {
                playerCells.computeIfAbsent(newKey, k -> new CopyOnWriteArrayList<>()).add(player);
            }
        }
        if (nowGlobal && !cur.global) {
            globalTrackers.add(cur.tracker);
            if (entity instanceof ServerPlayer player) {
                globalPlayers.add(player);
            }
        }
        byId.put(entity.getId(), new Entry(entity, cur.tracker, newKey, cur.scaledRange, nowGlobal));
    }

    /** Reconciles grid cells for all tracked entities that crossed a 256-block cell boundary. */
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

    /** Collects tracked entities in the local 3x3 cells (plus prior cells on teleport and globals). */
    public ObjectCollection<ChunkMap.TrackedEntity> collectNear(ServerPlayer player,
                                                                SectionPos lastSectionPos,
                                                                ChunkMap.TrackedEntity selfTracker,
                                                                int serverViewDistance) {
        syncEntity(player, serverViewDistance);
        int nx = Mth.floor(player.getX()) >> CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> SECTION_TO_CELL_SHIFT);
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> SECTION_TO_CELL_SHIFT);
        ObjectArrayList<ChunkMap.TrackedEntity> result = new ObjectArrayList<>(32);
        boolean sawSelf = false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket =
                    cells.get(ChunkPos.asLong(nx + dx, nz + dz));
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
            for (int dx = -1; dx <= 1; dx++) {
                int cx = ox + dx;
                for (int dz = -1; dz <= 1; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= 1 && Math.abs(cz - nz) <= 1) {
                        continue;
                    }
                    CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket =
                        cells.get(ChunkPos.asLong(cx, cz));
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

    /** Collects players in the local 3x3 cells (plus prior cells on teleport and globals). */
    public List<ServerPlayer> collectNearPlayers(ServerPlayer player, SectionPos lastSectionPos) {
        int nx = Mth.floor(player.getX()) >> CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> SECTION_TO_CELL_SHIFT);
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> SECTION_TO_CELL_SHIFT);
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(ChunkPos.asLong(nx + dx, nz + dz));
                if (bucket != null) {
                    result.addAll(bucket);
                }
            }
        }
        if (ox != nx || oz != nz) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = ox + dx;
                for (int dz = -1; dz <= 1; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= 1 && Math.abs(cz - nz) <= 1) {
                        continue;
                    }
                    CopyOnWriteArrayList<ServerPlayer> bucket =
                        playerCells.get(ChunkPos.asLong(cx, cz));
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

    /** Collects players in the local 3x3 256-block cells around one block position (plus globals). */
    public List<ServerPlayer> collectNearPlayersAt(int blockX, int blockZ) {
        int cx = blockX >> CELL_SHIFT;
        int cz = blockZ >> CELL_SHIFT;
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                CopyOnWriteArrayList<ServerPlayer> bucket =
                    playerCells.get(ChunkPos.asLong(cx + dx, cz + dz));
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

    /** Returns true when a duplicate same-tick sub-4-block move within the same 16-block section
     * can safely coalesce its redundant entity-map tracker scan; otherwise records the new stamp. */
    public boolean shouldCoalesceMove(ServerPlayer player, long gameTime, SectionPos lastSectionPos) {
        SectionPos current = SectionPos.of(player);
        if (lastSectionPos == null || !lastSectionPos.equals(current)) {
            moveStamps.put(player.getId(), new MoveStamp(gameTime, player.getX(), player.getZ()));
            return false;
        }
        MoveStamp stamp = moveStamps.get(player.getId());
        if (stamp != null && stamp.tick == gameTime) {
            double dx = player.getX() - stamp.x;
            double dz = player.getZ() - stamp.z;
            if (dx * dx + dz * dz < 16.0D) {
                return true;
            }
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

    private void removeFromCell(long key, ChunkMap.TrackedEntity tracker, Entity entity) {
        CopyOnWriteArrayList<ChunkMap.TrackedEntity> bucket = cells.get(key);
        if (bucket != null) {
            bucket.remove(tracker);
            if (bucket.isEmpty()) {
                cells.remove(key, bucket);
            }
        }
        if (entity instanceof ServerPlayer player) {
            CopyOnWriteArrayList<ServerPlayer> pb = playerCells.get(key);
            if (pb != null) {
                pb.remove(player);
                if (pb.isEmpty()) {
                    playerCells.remove(key, pb);
                }
            }
        }
    }

    private static boolean isGlobal(Entity entity, int scaledRange, int serverViewDistance) {
        int viewCap = Math.max(2, serverViewDistance) * 16;
        return Math.min(scaledRange, viewCap) > NORMAL_RANGE_LIMIT || entity.isVehicle();
    }

    private static long cellKey(Entity entity) {
        return ChunkPos.asLong(Mth.floor(entity.getX()) >> CELL_SHIFT,
            Mth.floor(entity.getZ()) >> CELL_SHIFT);
    }
}
