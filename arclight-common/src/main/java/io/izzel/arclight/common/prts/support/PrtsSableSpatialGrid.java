/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lock-free 64x64 coarse spatial index over active Sable SubLevels. Published atomically at the
 * end of each physics step so parallel entity/BE workers replace O(N) broad-phase scans with
 * O(1) zero-allocation cell probes.
 */
public final class PrtsSableSpatialGrid {

    private static final int CELL_SHIFT = 6; // 64x64 blocks per cell
    private static final int MAX_CELLS_PER_SUBLEVEL = 64;
    private static final int MAX_QUERY_CELLS = 16;

    private static final class Entry {
        final Object subLevel;
        final double minX;
        final double minY;
        final double minZ;
        final double maxX;
        final double maxY;
        final double maxZ;

        Entry(Object subLevel, double minX, double minY, double minZ,
              double maxX, double maxY, double maxZ) {
            this.subLevel = subLevel;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        boolean intersects(double qMinX, double qMinY, double qMinZ,
                           double qMaxX, double qMaxY, double qMaxZ) {
            return this.maxX > qMinX && this.minX < qMaxX
                && this.maxY > qMinY && this.minY < qMaxY
                && this.maxZ > qMinZ && this.minZ < qMaxZ;
        }
    }

    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(new Entry[0], new Entry[0], null);

        final Entry[] all;
        final Entry[] oversized;
        @Nullable
        final Long2ObjectOpenHashMap<Entry[]> cells;

        Snapshot(Entry[] all, Entry[] oversized, @Nullable Long2ObjectOpenHashMap<Entry[]> cells) {
            this.all = all;
            this.oversized = oversized;
            this.cells = cells;
        }
    }

    private static final ConcurrentHashMap<Level, Snapshot> SNAPSHOTS = new ConcurrentHashMap<>();

    private static volatile boolean handlesResolved;
    private static volatile boolean handlesAvailable;
    private static MethodHandle subLevelIsRemoved;
    private static MethodHandle subLevelBoundingBox;
    private static MethodHandle boxMinX;
    private static MethodHandle boxMinY;
    private static MethodHandle boxMinZ;
    private static MethodHandle boxMaxX;
    private static MethodHandle boxMaxY;
    private static MethodHandle boxMaxZ;

    private PrtsSableSpatialGrid() {
    }

    private static boolean ensureHandles() {
        if (handlesResolved) {
            return handlesAvailable;
        }
        synchronized (PrtsSableSpatialGrid.class) {
            if (handlesResolved) {
                return handlesAvailable;
            }
            try {
                ClassLoader cl = Thread.currentThread().getContextClassLoader();
                if (cl == null) {
                    cl = PrtsSableSpatialGrid.class.getClassLoader();
                }
                Class<?> subLevelClass = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel", false, cl);
                Class<?> bbox3dcClass = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc", false, cl);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                subLevelIsRemoved = lookup.findVirtual(subLevelClass, "isRemoved", MethodType.methodType(boolean.class));
                subLevelBoundingBox = lookup.findVirtual(subLevelClass, "boundingBox", MethodType.methodType(bbox3dcClass));
                boxMinX = lookup.findVirtual(bbox3dcClass, "minX", MethodType.methodType(double.class));
                boxMinY = lookup.findVirtual(bbox3dcClass, "minY", MethodType.methodType(double.class));
                boxMinZ = lookup.findVirtual(bbox3dcClass, "minZ", MethodType.methodType(double.class));
                boxMaxX = lookup.findVirtual(bbox3dcClass, "maxX", MethodType.methodType(double.class));
                boxMaxY = lookup.findVirtual(bbox3dcClass, "maxY", MethodType.methodType(double.class));
                boxMaxZ = lookup.findVirtual(bbox3dcClass, "maxZ", MethodType.methodType(double.class));
                handlesAvailable = true;
            } catch (Throwable ignored) {
                handlesAvailable = false;
            } finally {
                handlesResolved = true;
            }
        }
        return handlesAvailable;
    }

    /** Rebuilds and atomically publishes the immutable 64x64 grid snapshot for {@code level}. */
    public static void rebuild(@Nullable Level level, @Nullable Collection<?> subLevels) {
        if (level == null || !ensureHandles()) {
            return;
        }
        if (subLevels == null || subLevels.isEmpty()) {
            SNAPSHOTS.put(level, Snapshot.EMPTY);
            return;
        }
        List<Entry> allList = new ArrayList<>(subLevels.size());
        List<Entry> oversizedList = new ArrayList<>();
        Long2ObjectOpenHashMap<List<Entry>> cellLists = new Long2ObjectOpenHashMap<>();
        try {
            for (Object sl : subLevels) {
                if (sl == null || (boolean) subLevelIsRemoved.invoke(sl)) {
                    continue;
                }
                Object box = subLevelBoundingBox.invoke(sl);
                if (box == null) {
                    continue;
                }
                double minX = (double) boxMinX.invoke(box);
                double minY = (double) boxMinY.invoke(box);
                double minZ = (double) boxMinZ.invoke(box);
                double maxX = (double) boxMaxX.invoke(box);
                double maxY = (double) boxMaxY.invoke(box);
                double maxZ = (double) boxMaxZ.invoke(box);
                if (!isValidBounds(minX, minY, minZ, maxX, maxY, maxZ)) {
                    continue;
                }
                Entry entry = new Entry(sl, minX, minY, minZ, maxX, maxY, maxZ);
                allList.add(entry);

                int cMinX = Mth.floor(minX) >> CELL_SHIFT;
                int cMaxX = Mth.floor(maxX) >> CELL_SHIFT;
                int cMinZ = Mth.floor(minZ) >> CELL_SHIFT;
                int cMaxZ = Mth.floor(maxZ) >> CELL_SHIFT;
                long span = (long) (cMaxX - cMinX + 1) * (long) (cMaxZ - cMinZ + 1);
                if (span <= 0L || span > MAX_CELLS_PER_SUBLEVEL) {
                    oversizedList.add(entry);
                } else {
                    for (int cx = cMinX; cx <= cMaxX; cx++) {
                        for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                            long key = ChunkPos.asLong(cx, cz);
                            List<Entry> bucket = cellLists.get(key);
                            if (bucket == null) {
                                bucket = new ArrayList<>(2);
                                cellLists.put(key, bucket);
                            }
                            bucket.add(entry);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
            SNAPSHOTS.remove(level);
            return;
        }
        if (allList.isEmpty()) {
            SNAPSHOTS.put(level, Snapshot.EMPTY);
            return;
        }
        Long2ObjectOpenHashMap<Entry[]> frozenCells = new Long2ObjectOpenHashMap<>(cellLists.size());
        for (var e : cellLists.long2ObjectEntrySet()) {
            frozenCells.put(e.getLongKey(), e.getValue().toArray(new Entry[0]));
        }
        SNAPSHOTS.put(level, new Snapshot(
            allList.toArray(new Entry[0]),
            oversizedList.toArray(new Entry[0]),
            frozenCells));
    }

    /**
     * Queries all active SubLevels intersecting {@code queryBox} using the published snapshot.
     * Returns null when no snapshot has been published yet so callers fall back to upstream.
     */
    @Nullable
    public static Iterable<?> queryIntersecting(@Nullable Level level, @Nullable Object queryBox) {
        if (level == null || queryBox == null || !handlesAvailable) {
            return null;
        }
        Snapshot snap = SNAPSHOTS.get(level);
        if (snap == null) {
            return null;
        }
        if (snap == Snapshot.EMPTY) {
            return Collections.emptyList();
        }
        double qMinX;
        double qMinY;
        double qMinZ;
        double qMaxX;
        double qMaxY;
        double qMaxZ;
        try {
            qMinX = (double) boxMinX.invoke(queryBox);
            qMinY = (double) boxMinY.invoke(queryBox);
            qMinZ = (double) boxMinZ.invoke(queryBox);
            qMaxX = (double) boxMaxX.invoke(queryBox);
            qMaxY = (double) boxMaxY.invoke(queryBox);
            qMaxZ = (double) boxMaxZ.invoke(queryBox);
        } catch (Throwable ignored) {
            return null;
        }

        int cMinX = Mth.floor(qMinX) >> CELL_SHIFT;
        int cMaxX = Mth.floor(qMaxX) >> CELL_SHIFT;
        int cMinZ = Mth.floor(qMinZ) >> CELL_SHIFT;
        int cMaxZ = Mth.floor(qMaxZ) >> CELL_SHIFT;

        if (cMinX == cMaxX && cMinZ == cMaxZ && snap.oversized.length == 0) {
            Entry[] bucket = snap.cells != null ? snap.cells.get(ChunkPos.asLong(cMinX, cMinZ)) : null;
            if (bucket == null) {
                return Collections.emptyList();
            }
            return filterBucket(bucket, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ);
        }

        long span = (long) (cMaxX - cMinX + 1) * (long) (cMaxZ - cMinZ + 1);
        if (span <= 0L || span > MAX_QUERY_CELLS || snap.cells == null) {
            return filterBucket(snap.all, qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ);
        }

        List<Object> hits = null;
        for (int cx = cMinX; cx <= cMaxX; cx++) {
            for (int cz = cMinZ; cz <= cMaxZ; cz++) {
                Entry[] bucket = snap.cells.get(ChunkPos.asLong(cx, cz));
                if (bucket == null) {
                    continue;
                }
                for (Entry entry : bucket) {
                    if (entry.intersects(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                        if (hits == null) {
                            hits = new ArrayList<>(2);
                            hits.add(entry.subLevel);
                        } else if (!containsIdentity(hits, entry.subLevel)) {
                            hits.add(entry.subLevel);
                        }
                    }
                }
            }
        }
        for (Entry entry : snap.oversized) {
            if (entry.intersects(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                if (hits == null) {
                    hits = new ArrayList<>(2);
                    hits.add(entry.subLevel);
                } else if (!containsIdentity(hits, entry.subLevel)) {
                    hits.add(entry.subLevel);
                }
            }
        }
        return hits == null ? Collections.emptyList() : hits;
    }

    private static List<Object> filterBucket(Entry[] bucket, double qMinX, double qMinY, double qMinZ,
                                             double qMaxX, double qMaxY, double qMaxZ) {
        List<Object> hits = null;
        for (Entry entry : bucket) {
            if (entry.intersects(qMinX, qMinY, qMinZ, qMaxX, qMaxY, qMaxZ)) {
                if (hits == null) {
                    hits = new ArrayList<>(2);
                }
                hits.add(entry.subLevel);
            }
        }
        return hits == null ? Collections.emptyList() : hits;
    }

    private static boolean containsIdentity(List<Object> list, Object candidate) {
        for (int i = 0, n = list.size(); i < n; i++) {
            if (list.get(i) == candidate) {
                return true;
            }
        }
        return false;
    }

    static boolean isValidBounds(double minX, double minY, double minZ,
                                 double maxX, double maxY, double maxZ) {
        return Double.isFinite(minX) && Double.isFinite(minY) && Double.isFinite(minZ)
            && Double.isFinite(maxX) && Double.isFinite(maxY) && Double.isFinite(maxZ)
            && maxX > minX && maxY > minY && maxZ > minZ;
    }

    /** Removes the cached spatial snapshot when a level unloads. */
    public static void clearLevel(@Nullable Level level) {
        if (level != null) {
            SNAPSHOTS.remove(level);
        }
    }
}
