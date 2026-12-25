/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.region;

import net.minecraft.world.entity.Entity;

import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dirty-epoch-stamped macro-region resident active entity slab cache. Reuses per-macro-region
 * entity region assignments across steady-state ticks when neither the entity tick list, region
 * topology generation, nor cross-chunk entity movement epoch has advanced.
 */
public final class MacroRegionResidentIndex {

    /** Immutable per-tick resident bucket snapshot aligned to one EntityTickList snapshot array. */
    public static final class EntityBucketSnapshot {
        private final long entityListEpoch;
        private final long topologyGeneration;
        private final long moveEpoch;
        private final int regionCount;
        private final int entityCount;
        private final byte[] regionOfIndex;
        private final int[] countsByRegion;
        private final int borderCount;

        EntityBucketSnapshot(long entityListEpoch, long topologyGeneration, long moveEpoch,
                             int regionCount, int entityCount, byte[] regionOfIndex,
                             int[] countsByRegion, int borderCount) {
            this.entityListEpoch = entityListEpoch;
            this.topologyGeneration = topologyGeneration;
            this.moveEpoch = moveEpoch;
            this.regionCount = regionCount;
            this.entityCount = entityCount;
            this.regionOfIndex = regionOfIndex;
            this.countsByRegion = countsByRegion;
            this.borderCount = borderCount;
        }

        public int regionCount() {
            return regionCount;
        }

        public int entityCount() {
            return entityCount;
        }

        public int regionOf(int index) {
            return index >= 0 && index < regionOfIndex.length ? regionOfIndex[index] : -1;
        }

        public int countInRegion(int regionId) {
            return regionId >= 0 && regionId < countsByRegion.length ? countsByRegion[regionId] : 0;
        }

        public int borderCount() {
            return borderCount;
        }

        boolean matches(long listEpoch, long topoGen, long curMoveEpoch, int curCount) {
            return entityListEpoch == listEpoch
                && topologyGeneration == topoGen
                && moveEpoch == curMoveEpoch
                && entityCount == curCount;
        }
    }

    private static final class WorldState {
        final AtomicLong moveEpoch = new AtomicLong();
        volatile EntityBucketSnapshot cachedEntities;
    }

    private static final ConcurrentHashMap<String, WorldState> BY_WORLD = new ConcurrentHashMap<>();
    private static final AtomicLong CACHE_HITS = new AtomicLong();
    private static final AtomicLong CACHE_REBUILDS = new AtomicLong();

    private MacroRegionResidentIndex() {
    }

    /** Marks that an entity crossed a chunk boundary in {@code worldId}, invalidating cached buckets. */
    public static void noteEntityCrossChunkMove(String worldId) {
        if (worldId == null) {
            return;
        }
        WorldState state = BY_WORLD.get(worldId);
        if (state != null) {
            state.moveEpoch.incrementAndGet();
        }
    }

    /** Returns a cached or freshly computed macro-region bucket snapshot for {@code entities}. */
    public static EntityBucketSnapshot resolveEntities(String worldId,
                                                       RegionTopology.MacroRegionSnapshot topo,
                                                       Entity[] entities, int count,
                                                       long entityListEpoch) {
        if (worldId == null || topo == null || entities == null || count <= 0) {
            return null;
        }
        WorldState state = BY_WORLD.computeIfAbsent(worldId, ignored -> new WorldState());
        long topoGen = topo.generation();
        long curMove = state.moveEpoch.get();
        EntityBucketSnapshot cached = state.cachedEntities;
        if (cached != null && entityListEpoch >= 0L
            && cached.matches(entityListEpoch, topoGen, curMove, count)) {
            CACHE_HITS.incrementAndGet();
            return cached;
        }
        int macroCount = Math.min(topo.regionCount(), 64);
        byte[] regionOf = new byte[count];
        int[] counts = new int[Math.max(1, macroCount)];
        int border = 0;
        for (int i = 0; i < count; i++) {
            Entity e = entities[i];
            if (e == null || e.isRemoved()) {
                regionOf[i] = -1;
                continue;
            }
            int r = topo.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
            if (r >= 0 && r < macroCount) {
                regionOf[i] = (byte) r;
                counts[r]++;
            } else {
                regionOf[i] = -1;
                border++;
            }
        }
        EntityBucketSnapshot built = new EntityBucketSnapshot(
            entityListEpoch, topoGen, curMove, macroCount, count, regionOf, counts, border);
        if (entityListEpoch >= 0L) {
            state.cachedEntities = built;
        }
        CACHE_REBUILDS.incrementAndGet();
        return built;
    }

    /** Evicts cached resident buckets when a world unloads. */
    public static void evictWorld(String worldId) {
        if (worldId != null) {
            BY_WORLD.remove(worldId);
        }
    }

    public static long cacheHits() {
        return CACHE_HITS.get();
    }

    public static long cacheRebuilds() {
        return CACHE_REBUILDS.get();
    }

    public static void resetStatsForTests() {
        BY_WORLD.clear();
        CACHE_HITS.set(0L);
        CACHE_REBUILDS.set(0L);
    }

    static int[] copyCounts(EntityBucketSnapshot snap) {
        return snap == null ? new int[0] : Arrays.copyOf(snap.countsByRegion, snap.countsByRegion.length);
    }
}
