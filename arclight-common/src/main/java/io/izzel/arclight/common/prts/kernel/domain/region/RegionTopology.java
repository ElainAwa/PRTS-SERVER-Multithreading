/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongMaps;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongIterator;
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
        private final boolean subTiledComponents;

        MacroRegionSnapshot(String worldId, Long2IntOpenHashMap chunkToMacroRegion,
                            int regionCount, long generation) {
            this(worldId, chunkToMacroRegion, regionCount, generation, false);
        }

        MacroRegionSnapshot(String worldId, Long2IntOpenHashMap chunkToMacroRegion,
                            int regionCount, long generation, boolean subTiledComponents) {
            this.worldId = worldId;
            this.chunkToMacroRegion = chunkToMacroRegion;
            this.regionCount = regionCount;
            this.generation = generation;
            this.subTiledComponents = subTiledComponents;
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

        /** True when at least one large 8-connected component was subdivided into spatial tiles
         * so adjacent tiles can touch across a chunk border (requiring halo-aware gate accounting). */
        public boolean hasSubTiledComponents() {
            return subTiledComponents;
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
    private final Long2LongOpenHashMap regionOfChunk = new Long2LongOpenHashMap();
    private final Long2LongOpenHashMap generations = new Long2LongOpenHashMap();
    private final LongOpenHashSet chunks = new LongOpenHashSet();
    private long snapshotGeneration;
    private volatile MacroRegionSnapshot snapshot;

    public RegionTopology(String worldId) {
        this.worldId = worldId;
        this.regionOfChunk.defaultReturnValue(Long.MIN_VALUE);
        this.generations.defaultReturnValue(0L);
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
        LongOpenHashSet distinctBefore = collectDistinctRegions();
        regroup();
        LongOpenHashSet distinctAfter = collectDistinctRegions();
        Change change = distinctAfter.size() < distinctBefore.size() ? Change.MERGED : Change.GREW;
        if (change == Change.MERGED || change == Change.SPLIT || change == Change.GREW) {
            bumpGenerations(distinctAfter);
        }
        return change;
    }

    /** Unloads one chunk; splitting one component into several bumps each new region. */
    public synchronized Change unload(long chunkPos) {
        if (!chunks.remove(chunkPos)) {
            return Change.NONE;
        }
        LongOpenHashSet distinctBefore = collectDistinctRegions();
        regroup();
        LongOpenHashSet distinctAfter = collectDistinctRegions();
        Change change = distinctAfter.size() > distinctBefore.size() ? Change.SPLIT : Change.SHRANK;
        if (change == Change.SPLIT || change == Change.SHRANK) {
            bumpGenerations(distinctAfter);
        }
        return change;
    }

    /** The region of one chunk, or null when the chunk is not loaded. */
    public synchronized Long regionOf(long chunkPos) {
        return regionOfChunk.containsKey(chunkPos) ? Long.valueOf(regionOfChunk.get(chunkPos)) : null;
    }

    /** The topology generation of one region; a reset of readings does not change it. */
    public synchronized long generationOf(long regionId) {
        return generations.get(regionId);
    }

    /** The current components. */
    public synchronized List<Region> regions() {
        Map<Long, Set<Long>> groups = new LinkedHashMap<>();
        var it = Long2LongMaps.fastIterator(regionOfChunk);
        while (it.hasNext()) {
            Long2LongMap.Entry entry = it.next();
            groups.computeIfAbsent(entry.getLongValue(), key -> new LinkedHashSet<>())
                .add(entry.getLongKey());
        }
        List<Region> regions = new ArrayList<>(groups.size());
        for (Map.Entry<Long, Set<Long>> group : groups.entrySet()) {
            regions.add(new Region(worldId, group.getKey(), Set.copyOf(group.getValue()),
                generations.get(group.getKey().longValue())));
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
            LongIterator it = chunks.iterator();
            while (it.hasNext()) {
                if (!desired.contains(it.nextLong())) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return;
            }
        }
        chunks.clear();
        chunks.addAll(desired);
        regroup();
        bumpGenerations(collectDistinctRegions());
    }

    /** A readout reset is a plain observation and never a topology change. */
    public synchronized void resetReadout() {
    }

    private LongOpenHashSet collectDistinctRegions() {
        LongOpenHashSet distinct = new LongOpenHashSet(Math.max(4, Math.min(64, regionOfChunk.size())));
        var it = Long2LongMaps.fastIterator(regionOfChunk);
        while (it.hasNext()) {
            distinct.add(it.next().getLongValue());
        }
        return distinct;
    }

    private void bumpGenerations(LongOpenHashSet regions) {
        LongIterator it = regions.iterator();
        while (it.hasNext()) {
            long region = it.nextLong();
            generations.put(region, generations.get(region) + 1L);
        }
    }

    private static final int SUB_TILE_MIN_CHUNKS = 128;
    private static final int MAX_SCHED_TILES = 64;

    private void regroup() {
        regionOfChunk.clear();
        int n = chunks.size();
        if (n == 0) {
            Long2IntOpenHashMap empty = new Long2IntOpenHashMap(4);
            empty.defaultReturnValue(-1);
            this.snapshot = new MacroRegionSnapshot(worldId, empty, 0, ++snapshotGeneration, false);
            return;
        }
        LongOpenHashSet unvisited = new LongOpenHashSet(chunks);
        Long2IntOpenHashMap chunkToMacro = new Long2IntOpenHashMap(Math.max(16, n * 2));
        chunkToMacro.defaultReturnValue(-1);
        int macroIdx = 0;
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue(Math.min(n, 256));
        long[] compBuf = new long[Math.min(n, 256)];
        List<long[]> components = null;
        boolean needsSubTile = false;
        LongIterator seedIt = chunks.iterator();
        while (seedIt.hasNext()) {
            long seed = seedIt.nextLong();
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
            if (compSize >= SUB_TILE_MIN_CHUNKS) {
                needsSubTile = true;
            }
            for (int i = 0; i < compSize; i++) {
                long member = compBuf[i];
                regionOfChunk.put(member, regionId);
                chunkToMacro.put(member, macroIdx);
            }
            if (components == null && (needsSubTile || n >= SUB_TILE_MIN_CHUNKS)) {
                components = new ArrayList<>(8);
            }
            if (components != null) {
                components.add(java.util.Arrays.copyOf(compBuf, compSize));
            }
            macroIdx++;
        }
        if (needsSubTile && components != null) {
            int subTiledCount = assignSpatialTiles(components, chunkToMacro);
            if (subTiledCount >= 2) {
                this.snapshot = new MacroRegionSnapshot(worldId, chunkToMacro, subTiledCount,
                    ++snapshotGeneration, true);
                return;
            }
        }
        this.snapshot = new MacroRegionSnapshot(worldId, chunkToMacro, macroIdx, ++snapshotGeneration, false);
    }

    /** Subdivides large connected components (>=128 chunks) into power-of-two spatial chunk tiles
     * while fitting all scheduling slots into [0, 64) for 64-bit gate masks. */
    private static int assignSpatialTiles(List<long[]> components, Long2IntOpenHashMap chunkToMacro) {
        int smallComps = 0;
        for (int c = 0, cn = components.size(); c < cn; c++) {
            if (components.get(c).length < SUB_TILE_MIN_CHUNKS) {
                smallComps++;
            }
        }
        int budget = MAX_SCHED_TILES - smallComps;
        if (budget < 2) {
            return 0;
        }
        int chosenShift = -1;
        LongOpenHashSet tileSet = new LongOpenHashSet(64);
        for (int shift = 2; shift <= 5; shift++) {
            int totalLargeTiles = 0;
            boolean fits = true;
            for (int c = 0, cn = components.size(); c < cn; c++) {
                long[] comp = components.get(c);
                if (comp.length < SUB_TILE_MIN_CHUNKS) {
                    continue;
                }
                tileSet.clear();
                for (int i = 0; i < comp.length; i++) {
                    int cx = (int) (comp[i] >> 32);
                    int cz = (int) comp[i];
                    tileSet.add(pack(cx >> shift, cz >> shift));
                }
                totalLargeTiles += tileSet.size();
                if (totalLargeTiles > budget) {
                    fits = false;
                    break;
                }
            }
            if (fits && totalLargeTiles >= 2) {
                chosenShift = shift;
                break;
            }
        }
        if (chosenShift < 0) {
            return 0;
        }
        Long2IntOpenHashMap tileToId = new Long2IntOpenHashMap(64);
        tileToId.defaultReturnValue(-1);
        int nextId = 0;
        for (int c = 0, cn = components.size(); c < cn; c++) {
            long[] comp = components.get(c);
            if (comp.length < SUB_TILE_MIN_CHUNKS) {
                int id = nextId++;
                for (int i = 0; i < comp.length; i++) {
                    chunkToMacro.put(comp[i], id);
                }
                continue;
            }
            tileToId.clear();
            for (int i = 0; i < comp.length; i++) {
                long member = comp[i];
                int cx = (int) (member >> 32);
                int cz = (int) member;
                long tk = pack(cx >> chosenShift, cz >> chosenShift);
                int id = tileToId.get(tk);
                if (id < 0) {
                    id = nextId++;
                    tileToId.put(tk, id);
                }
                chunkToMacro.put(member, id);
            }
        }
        return nextId;
    }
}
