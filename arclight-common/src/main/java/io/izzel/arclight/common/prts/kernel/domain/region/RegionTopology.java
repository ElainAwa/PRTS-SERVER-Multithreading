/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The eight-connected region topology: the loaded chunks are grouped by Chebyshev distance 1 into
 * components, each component carries a region id and a monotone topology generation, and the
 * generation advances only when two components really merge or one really splits; a plain readout
 * reset or a worker change never moves it. */
public final class RegionTopology {

    /** One connected component: its region id and the chunks it contains. */
    public record Region(String worldId, long regionId, Set<Long> chunks, long generation) {
    }

    /** What one load/unload did to the topology. */
    public enum Change {
        NONE,
        MERGED,
        SPLIT,
        GREW,
        SHRANK
    }

    /** Immutable lock-free macro-region lookup snapshot shared by production schedulers and readouts. */
    public static final class MacroRegionSnapshot {
        private final String worldId;
        private final Long2IntOpenHashMap chunkToMacroRegion;
        private final int regionCount;
        private final long generation;

        MacroRegionSnapshot(String worldId, Long2IntOpenHashMap chunkToMacroRegion,
                            int regionCount, long generation) {
            this.worldId = worldId;
            this.chunkToMacroRegion = chunkToMacroRegion;
            this.regionCount = regionCount;
            this.generation = generation;
        }

        public String worldId() {
            return worldId;
        }

        public int regionCount() {
            return regionCount;
        }

        public long generation() {
            return generation;
        }

        /** Returns the 0-based macro-region ID of {@code chunkPos} (in {@link RegionTopology#pack} encoding),
         * or -1 if not present. */
        public int macroRegionOf(long chunkPos) {
            return chunkToMacroRegion.get(chunkPos);
        }

        /** Returns the 0-based macro-region ID of chunk coordinates {@code (cx, cz)}, or -1 if absent. */
        public int macroRegionOf(int cx, int cz) {
            return chunkToMacroRegion.get(pack(cx, cz));
        }

        /** Returns the 0-based macro-region ID of a Minecraft {@code ChunkPos.asLong(cx, cz)} key,
         * or -1 if not present. */
        public int macroRegionOfChunkPos(long chunkPosAsLong) {
            return macroRegionOf((int) chunkPosAsLong, (int) (chunkPosAsLong >>> 32));
        }
    }

    /** Packs chunk coordinates {@code (x, z)} into {@link RegionTopology}'s key encoding. */
    public static long pack(int x, int z) {
        return (((long) x) << 32) | (z & 0xFFFFFFFFL);
    }

    private final String worldId;
    private final Map<Long, Long> regionOfChunk = new LinkedHashMap<>();
    private final Map<Long, Long> generations = new LinkedHashMap<>();
    private final Set<Long> chunks = new LinkedHashSet<>();
    private long snapshotGeneration;
    private volatile MacroRegionSnapshot snapshot;

    public RegionTopology(String worldId) {
        this.worldId = worldId;
        Long2IntOpenHashMap empty = new Long2IntOpenHashMap(4);
        empty.defaultReturnValue(-1);
        this.snapshot = new MacroRegionSnapshot(worldId, empty, 0, 0L);
    }

    /** Returns the latest lock-free macro-region snapshot for production scheduling. */
    public MacroRegionSnapshot snapshot() {
        return snapshot;
    }

    /** Loads one chunk; connecting two components merges them and bumps their generation. */
    public synchronized Change load(long chunkPos) {
        if (!chunks.add(chunkPos)) {
            return Change.NONE;
        }
        Map<Long, Long> before = new LinkedHashMap<>(regionOfChunk);
        Set<Long> distinctBefore = new LinkedHashSet<>(before.values());
        regroup();
        Set<Long> distinctAfter = new LinkedHashSet<>(regionOfChunk.values());
        Change change = distinctAfter.size() < distinctBefore.size() ? Change.MERGED : Change.GREW;
        if (change == Change.MERGED || change == Change.SPLIT || change == Change.GREW) {
            for (long region : distinctAfter) {
                generations.merge(region, 1L, Long::sum);
            }
        }
        return change;
    }

    /** Unloads one chunk; splitting one component into several bumps each new region. */
    public synchronized Change unload(long chunkPos) {
        if (!chunks.remove(chunkPos)) {
            return Change.NONE;
        }
        Set<Long> distinctBefore = new LinkedHashSet<>(regionOfChunk.values());
        regroup();
        Set<Long> distinctAfter = new LinkedHashSet<>(regionOfChunk.values());
        Change change = distinctAfter.size() > distinctBefore.size() ? Change.SPLIT : Change.SHRANK;
        if (change == Change.SPLIT || change == Change.SHRANK) {
            for (long region : distinctAfter) {
                generations.merge(region, 1L, Long::sum);
            }
        }
        return change;
    }

    /** The region of one chunk, or null when the chunk is not loaded. */
    public synchronized Long regionOf(long chunkPos) {
        return regionOfChunk.get(chunkPos);
    }

    /** The topology generation of one region; a reset of readings does not change it. */
    public synchronized long generationOf(long regionId) {
        return generations.getOrDefault(regionId, 0L);
    }

    /** The current components. */
    public synchronized List<Region> regions() {
        Map<Long, Set<Long>> groups = new LinkedHashMap<>();
        for (Map.Entry<Long, Long> entry : regionOfChunk.entrySet()) {
            groups.computeIfAbsent(entry.getValue(), key -> new LinkedHashSet<>())
                .add(entry.getKey());
        }
        List<Region> regions = new ArrayList<>();
        for (Map.Entry<Long, Set<Long>> group : groups.entrySet()) {
            regions.add(new Region(worldId, group.getKey(), Set.copyOf(group.getValue()),
                generations.getOrDefault(group.getKey(), 0L)));
        }
        return List.copyOf(regions);
    }

    /** Synchronizes the full observed chunk set in O(N) with a single topology pass, advancing
     * each resulting component's generation once only when loaded membership actually changed. */
    public synchronized void syncObserved(long[] desiredChunks) {
        LongOpenHashSet desired = new LongOpenHashSet(Math.max(16, desiredChunks.length));
        for (long chunk : desiredChunks) {
            desired.add(chunk);
        }
        if (desired.size() == chunks.size()) {
            boolean same = true;
            for (long existing : chunks) {
                if (!desired.contains(existing)) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return;
            }
        }
        chunks.clear();
        for (long chunk : desiredChunks) {
            chunks.add(chunk);
        }
        regroup();
        LongOpenHashSet distinctAfter = new LongOpenHashSet();
        for (long region : regionOfChunk.values()) {
            distinctAfter.add(region);
        }
        for (long region : distinctAfter) {
            generations.merge(region, 1L, Long::sum);
        }
    }

    /** A readout reset is a plain observation and never a topology change. */
    public synchronized void resetReadout() {
    }

    private void regroup() {
        regionOfChunk.clear();
        int n = chunks.size();
        if (n == 0) {
            Long2IntOpenHashMap empty = new Long2IntOpenHashMap(4);
            empty.defaultReturnValue(-1);
            this.snapshot = new MacroRegionSnapshot(worldId, empty, 0, ++snapshotGeneration);
            return;
        }
        LongOpenHashSet unvisited = new LongOpenHashSet(n);
        for (long c : chunks) {
            unvisited.add(c);
        }
        Long2IntOpenHashMap chunkToMacro = new Long2IntOpenHashMap(Math.max(16, n * 2));
        chunkToMacro.defaultReturnValue(-1);
        int macroIdx = 0;
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(Math.min(n, 256));
        long[] compBuf = new long[Math.min(n, 256)];
        for (long seed : chunks) {
            if (!unvisited.remove(seed)) {
                continue;
            }
            int compSize = 0;
            long regionId = seed;
            queue.enqueue(seed);
            while (!queue.isEmpty()) {
                long node = queue.dequeueLong();
                if (compSize == compBuf.length) {
                    compBuf = java.util.Arrays.copyOf(compBuf, compBuf.length << 1);
                }
                compBuf[compSize++] = node;
                if (node < regionId) {
                    regionId = node;
                }
                int x = (int) (node >> 32);
                int z = (int) node;
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        long neighbour = (((long) (x + dx)) << 32) | ((z + dz) & 0xFFFFFFFFL);
                        if (unvisited.remove(neighbour)) {
                            queue.enqueue(neighbour);
                        }
                    }
                }
            }
            Long boxedRegion = Long.valueOf(regionId);
            for (int i = 0; i < compSize; i++) {
                regionOfChunk.put(compBuf[i], boxedRegion);
                chunkToMacro.put(compBuf[i], macroIdx);
            }
            macroIdx++;
        }
        this.snapshot = new MacroRegionSnapshot(worldId, chunkToMacro, macroIdx, ++snapshotGeneration);
    }

    private static List<Long> neighbours(long chunkPos) {
        int x = (int) (chunkPos >> 32);
        int z = (int) chunkPos;
        List<Long> neighbours = new ArrayList<>(8);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                neighbours.add((((long) (x + dx)) << 32) | ((z + dz) & 0xFFFFFFFFL));
            }
        }
        return neighbours;
    }
}
