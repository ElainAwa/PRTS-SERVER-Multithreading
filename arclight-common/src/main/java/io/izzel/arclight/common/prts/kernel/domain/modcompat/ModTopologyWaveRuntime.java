/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntConsumer;

/** Universal dual-key union-find wave runtime shared by phase B (block entities, scheduled ticks,
 * random ticks, modded entities) and phase C (central EventBus loops such as MineColonies and AE2).
 * Units sharing either a TopologyKey or any Adaptive ChunkFootprint chunk merge into one ordered
 * super-island, while disjoint super-islands execute concurrently on the shared {@link WorkerPool}
 * under process-wide {@link ModLaneCoordinator} exclusion and {@link ModWaveScope} write guards. */
public final class ModTopologyWaveRuntime {

    /** One third-party schedulable unit submitted to a phase B/C compatibility wave. */
    public record WorkUnit(String worldId, String circuitGroup, ModDomain.Kind domain,
                           ModDomain.Tier tier, String topologyKey, String processMutexKey,
                           long[] initialChunks, int haloRadius, int sectionY, Runnable action) {
        /** Sentinel sectionY indicating 2D chunk-level scheduling (no vertical section affinity). */
        public static final int SECTION_Y_UNSET = Integer.MIN_VALUE;

        public WorkUnit(String worldId, String circuitGroup, ModDomain.Kind domain,
                        ModDomain.Tier tier, String topologyKey, String processMutexKey,
                        long[] initialChunks, int haloRadius, Runnable action) {
            this(worldId, circuitGroup, domain, tier, topologyKey, processMutexKey,
                initialChunks, haloRadius, SECTION_Y_UNSET, action);
        }

        /** Returns a stable per-instance or per-cell adaptive footprint key so spatially sharded
         * units with empty {@code topologyKey} persist and reload learned conflict chunks without
         * polluting the entire class circuit group. */
        public String adaptiveKey() {
            if (topologyKey != null && !topologyKey.isEmpty()) {
                return topologyKey;
            }
            if (initialChunks != null && initialChunks.length > 0 && circuitGroup != null && !circuitGroup.isEmpty()) {
                return "cell:" + circuitGroup + ":" + initialChunks[0];
            }
            return circuitGroup != null ? circuitGroup : "";
        }
    }

    /** Merged super-island of causally or spatially coupled work units with precomputed budget anchors. */
    public static final class SuperIsland {
        private final int islandId;
        private final List<WorkUnit> units;
        private final String[] processMutexKeys;
        private final LongOpenHashSet footprintChunks;
        private final String primaryFootprintKey;
        private final String primaryCircuitGroup;
        private final ModDomain.Tier primaryTier;
        private final long anchorChunk;
        private final long budgetFingerprint;
        private final String budgetLabel;

        public SuperIsland(int islandId, List<WorkUnit> units, String[] processMutexKeys,
                           LongOpenHashSet footprintChunks, String primaryFootprintKey,
                           String primaryCircuitGroup, ModDomain.Tier primaryTier) {
            this.islandId = islandId;
            this.units = units;
            this.processMutexKeys = processMutexKeys;
            this.footprintChunks = footprintChunks;
            this.primaryFootprintKey = primaryFootprintKey;
            this.primaryCircuitGroup = primaryCircuitGroup;
            this.primaryTier = primaryTier;
            this.anchorChunk = computeAnchorChunk(units, footprintChunks);
            this.budgetFingerprint = computeBudgetFingerprint(this.anchorChunk, primaryCircuitGroup);
            this.budgetLabel = computeBudgetLabel(primaryCircuitGroup);
        }

        public int islandId() {
            return islandId;
        }

        public List<WorkUnit> units() {
            return units;
        }

        public String[] processMutexKeys() {
            return processMutexKeys;
        }

        public LongOpenHashSet footprintChunks() {
            return footprintChunks;
        }

        public String primaryFootprintKey() {
            return primaryFootprintKey;
        }

        public String primaryCircuitGroup() {
            return primaryCircuitGroup;
        }

        public ModDomain.Tier primaryTier() {
            return primaryTier;
        }

        /** Precomputed stable anchor chunk preferring minimum unit seed chunk over halo footprint. */
        public long anchorChunk() {
            return anchorChunk;
        }

        /** Precomputed stable 64-bit fingerprint for per-island offender tracking across rebuilds. */
        public long budgetFingerprint() {
            return budgetFingerprint;
        }

        /** Short human-readable label for budget and offender diagnostics. */
        public String budgetLabel() {
            return budgetLabel;
        }

        private static long computeAnchorChunk(List<WorkUnit> units, LongOpenHashSet footprintChunks) {
            boolean found = false;
            long best = 0L;
            if (units != null) {
                for (int i = 0, n = units.size(); i < n; i++) {
                    long[] init = units.get(i).initialChunks();
                    if (init != null && init.length > 0) {
                        long c = init[0];
                        if (!found || Long.compare(c, best) < 0) {
                            best = c;
                            found = true;
                        }
                    }
                }
            }
            if (!found && footprintChunks != null && !footprintChunks.isEmpty()) {
                var it = footprintChunks.iterator();
                while (it.hasNext()) {
                    long c = it.nextLong();
                    if (!found || Long.compare(c, best) < 0) {
                        best = c;
                        found = true;
                    }
                }
            }
            return best;
        }

        private static long computeBudgetFingerprint(long anchorChunk, String circuitGroup) {
            long h = anchorChunk ^ ((long) (circuitGroup != null ? circuitGroup.hashCode() : 0) * 0x9E3779B97F4A7C15L);
            h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
            h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
            return h ^ (h >>> 31);
        }

        private static String computeBudgetLabel(String circuitGroup) {
            if (circuitGroup == null || circuitGroup.isEmpty()) {
                return "";
            }
            String s = circuitGroup.startsWith("cls:") ? circuitGroup.substring(4) : circuitGroup;
            int dot = s.lastIndexOf('.');
            return dot >= 0 && dot + 1 < s.length() ? s.substring(dot + 1) : s;
        }

        /** Returns the instance- or cell-scoped key eligible for {@link AdaptiveFootprintRegistry},
         * or empty string for lane-wide islands. */
        public String adaptiveFootprintKey() {
            if (units != null && !units.isEmpty()) {
                WorkUnit head = units.get(0);
                String key = head.adaptiveKey();
                if (!key.isEmpty() && !key.equals(head.circuitGroup())) {
                    return key;
                }
                return "";
            }
            if (primaryFootprintKey == null || primaryFootprintKey.isEmpty()
                || primaryFootprintKey.equals(primaryCircuitGroup)) {
                return "";
            }
            return primaryFootprintKey;
        }
    }

    /** Read-only wave telemetry snapshot for diagnostics and verification. */
    public record Stats(long wavesExecuted, long islandsExecuted, long unitsExecuted,
                        long isolatedFailures, long crossIslandConflicts) {
    }

    /** Snapshot of the heaviest island observed in a multi-island wave for operator diagnostics. */
    public record HeaviestIsland(String worldId, ModDomain.Kind domain, String label,
                                 int units, int chunks, int centerBlockX, int centerBlockZ,
                                 long emaNanos, long waveTotalNanos, int waveIslands,
                                 boolean chunkDag) {
        public HeaviestIsland(String worldId, ModDomain.Kind domain, String label,
                              int units, int chunks, int centerBlockX, int centerBlockZ,
                              long emaNanos, long waveTotalNanos, int waveIslands) {
            this(worldId, domain, label, units, chunks, centerBlockX, centerBlockZ,
                emaNanos, waveTotalNanos, waveIslands, false);
        }
    }

    private static final int CHUNK_DAG_MIN_CHUNKS = 7;
    private static final int CHUNK_DAG_MIN_UNITS = 32;
    private static final int SECTION_SPLIT_MIN_UNITS = 64;
    private static final int MAX_SECTION_ESCAPE_CHUNKS_PER_WORLD = 4096;
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.Set<Long>>
        SECTION_ESCAPE_CHUNKS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Records a chunk that experienced a cross-section write escape under 3D BE splitting so
     * subsequent wave builds keep that chunk in 2D mode (fail-closed self-healing). */
    public static void recordSectionEscape(String worldId, long chunkKey) {
        if (worldId == null || worldId.isEmpty()) {
            return;
        }
        java.util.Set<Long> set = SECTION_ESCAPE_CHUNKS.computeIfAbsent(
            worldId, k -> java.util.concurrent.ConcurrentHashMap.newKeySet());
        if (set.size() < MAX_SECTION_ESCAPE_CHUNKS_PER_WORLD && set.add(chunkKey)) {
            AdaptiveFootprintRegistry.bumpVersion();
        }
    }

    /** Returns whether 3D vertical section sub-splitting is disabled for {@code chunkKey}. */
    public static boolean isSectionSplitDisabled(String worldId, long chunkKey) {
        if (worldId == null || worldId.isEmpty()) {
            return false;
        }
        java.util.Set<Long> set = SECTION_ESCAPE_CHUNKS.get(worldId);
        return set != null && set.contains(chunkKey);
    }

    /** Evicts per-world EWMA and 3D section escape caches when a dimension unloads. */
    public static void evictWorld(String worldId) {
        if (worldId == null || worldId.isEmpty()) {
            return;
        }
        ENTITY_ISLAND_EWMA_BY_WORLD.remove(worldId);
        if (SECTION_ESCAPE_CHUNKS.remove(worldId) != null) {
            AdaptiveFootprintRegistry.bumpVersion();
        }
    }
    private static final int ENTITY_CHUNK_DAG_MIN_CHUNKS = 4;
    private static final int ENTITY_CHUNK_DAG_MIN_UNITS = 12;
    static final int MAX_ENTITY_ISLAND_CHUNKS = 12;
    static final int MAX_ENTITY_ISLAND_UNITS = 24;
    static final int MAX_BE_ISLAND_CHUNKS = 16;
    static final int MAX_BE_ISLAND_UNITS = 64;
    /** Micro-island coalescing caps kept strictly below buildChunkDagPlan thresholds (32 BE / 12 ENT)
     * so coalesced same-sector bins never trigger secondary ChunkDagPlan re-splitting. */
    static final int MICRO_COALESCE_MAX_BE_UNITS = 31;
    static final int MICRO_COALESCE_MAX_BE_CHUNKS = 12;
    static final int MICRO_COALESCE_MAX_ENTITY_UNITS = 11;
    static final int MICRO_COALESCE_MAX_ENTITY_CHUNKS = 8;

    // One entry per anchor: keep the same map iteration order for deterministic shard IDs.
    private static final class ShardBucket {
        final List<WorkUnit> units = new ArrayList<>(8);
        long chunkKey;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        int minSy = Integer.MIN_VALUE, maxSy = Integer.MAX_VALUE;
        int radius;
    }

    /** Precomputed radius-aware heterogeneous chunk conflict DAG plan for oversized islands.
     * Two shards u != v receive an edge iff max(|dx|,|dz|) <= shardRadii[u] + shardRadii[v],
     * with optional 3D vertical section bounding boxes when heavy BE chunks sub-split by sectionY. */
    static final class ChunkDagPlan {
        final WorkUnit[][] chunkShards;
        final long[] chunkKeys;
        final int[] shardRadii;
        final int[] boxMinCx;
        final int[] boxMaxCx;
        final int[] boxMinCz;
        final int[] boxMaxCz;
        final int[] boxMinSy;
        final int[] boxMaxSy;
        final long[] shardCostNanos;
        final FlatDagScheduler.Graph graph;
        final WorkUnit[] tailUnits;
        final long[] tailExtraChunks;

        ChunkDagPlan(WorkUnit[][] chunkShards, long[] chunkKeys, int[] shardRadii,
                     int[] boxMinCx, int[] boxMaxCx, int[] boxMinCz, int[] boxMaxCz,
                     int[] boxMinSy, int[] boxMaxSy,
                     FlatDagScheduler.Graph graph, WorkUnit[] tailUnits, long[] tailExtraChunks) {
            this.chunkShards = chunkShards;
            this.chunkKeys = chunkKeys;
            this.shardRadii = shardRadii;
            this.boxMinCx = boxMinCx;
            this.boxMaxCx = boxMaxCx;
            this.boxMinCz = boxMinCz;
            this.boxMaxCz = boxMaxCz;
            this.boxMinSy = boxMinSy;
            this.boxMaxSy = boxMaxSy;
            this.shardCostNanos = new long[chunkShards.length];
            this.graph = graph;
            this.tailUnits = tailUnits;
            this.tailExtraChunks = tailExtraChunks;
        }

        // Recomposition can keep both waves alive. Only the timing samples
        // are mutable. Geometry and the fixed conflict graph can be shared.
        ChunkDagPlan(ChunkDagPlan prior) {
            this.chunkShards = prior.chunkShards;
            this.chunkKeys = prior.chunkKeys;
            this.shardRadii = prior.shardRadii;
            this.boxMinCx = prior.boxMinCx;
            this.boxMaxCx = prior.boxMaxCx;
            this.boxMinCz = prior.boxMinCz;
            this.boxMaxCz = prior.boxMaxCz;
            this.boxMinSy = prior.boxMinSy;
            this.boxMaxSy = prior.boxMaxSy;
            this.shardCostNanos = prior.shardCostNanos.clone();
            this.graph = prior.graph;
            this.tailUnits = prior.tailUnits;
            this.tailExtraChunks = prior.tailExtraChunks;
        }

        ModWaveScope forkScope(ModWaveScope parent, int shardIdx) {
            if (boxMinSy != null && shardIdx >= 0 && shardIdx < boxMinSy.length
                    && (boxMinSy[shardIdx] != Integer.MIN_VALUE || boxMaxSy[shardIdx] != Integer.MAX_VALUE)) {
                return parent.forkSubShardBox3D(
                    boxMinCx[shardIdx], boxMaxCx[shardIdx],
                    boxMinCz[shardIdx], boxMaxCz[shardIdx],
                    boxMinSy[shardIdx], boxMaxSy[shardIdx]);
            }
            if (boxMinCx != null && shardIdx >= 0 && shardIdx < boxMinCx.length) {
                return parent.forkSubShardBox(
                    boxMinCx[shardIdx], boxMaxCx[shardIdx], boxMinCz[shardIdx], boxMaxCz[shardIdx]);
            }
            return parent.forkSubShard(chunkKeys[shardIdx], shardRadii[shardIdx]);
        }

        void recordShardCost(int shardIdx, long elapsedNanos) {
            if (shardIdx < 0 || shardIdx >= shardCostNanos.length) {
                return;
            }
            long clamped = Math.max(1L, elapsedNanos);
            long prev = shardCostNanos[shardIdx];
            shardCostNanos[shardIdx] = prev == 0L ? clamped : ((prev * 7L + clamped) >>> 3);
        }
    }

    /** Immutable cached flat DAG skeleton pairing one bounded {@link PreparedWave} with one lane
     * wave so repeated {@code launchUnifiedWavesAsync} calls skip O(N+E) edge reconstruction and
     * preserve a frozen {@code laneIslandAtSlot} snapshot immune to concurrent order refreshes. */
    static final class StaticUnifiedGraph {
        final PreparedWave laneWave;
        final int boundedOrderEpoch;
        final int flatBoundedCount;
        final int totalNodes;
        final int[] nodeIsland;
        final int[] nodeShard;
        final int[] islandNodeCounts;
        final int[] laneIslandAtSlot;
        final String[] boundedFootprintKeys;
        final String[] laneFootprintKeys;
        final FlatDagScheduler.Graph unifiedGraph;

        StaticUnifiedGraph(PreparedWave laneWave, int boundedOrderEpoch,
                           int flatBoundedCount, int totalNodes, int[] nodeIsland, int[] nodeShard,
                           int[] islandNodeCounts, int[] laneIslandAtSlot,
                           String[] boundedFootprintKeys, String[] laneFootprintKeys,
                           FlatDagScheduler.Graph unifiedGraph) {
            this.laneWave = laneWave;
            this.boundedOrderEpoch = boundedOrderEpoch;
            this.flatBoundedCount = flatBoundedCount;
            this.totalNodes = totalNodes;
            this.nodeIsland = nodeIsland;
            this.nodeShard = nodeShard;
            this.islandNodeCounts = islandNodeCounts;
            this.laneIslandAtSlot = laneIslandAtSlot;
            this.boundedFootprintKeys = boundedFootprintKeys;
            this.laneFootprintKeys = laneFootprintKeys;
            this.unifiedGraph = unifiedGraph;
        }

        boolean matches(PreparedWave b, PreparedWave l) {
            // Bounded slots follow dispatch costs. Lane slots follow the fixed
            // order of this specific wave, independent of its timing samples.
            return this.laneWave == l && this.boundedOrderEpoch == b.orderEpoch();
        }
    }

    /** Pre-partitioned, cost-adaptive LPT wave plan reusable across steady-state ticks with zero
     * per-tick union-find or footprint rebuilding. */
    public static final class PreparedWave {
        private final String worldId;
        private final SuperIsland[] islands;
        private final Long2IntOpenHashMap declaredOwner;
        private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<int[]> sharedChunkOwners;
        private final FlatDagScheduler.Graph islandConflictGraph;
        private volatile StaticUnifiedGraph cachedUnifiedGraph;
        private volatile LaneGraph cachedLaneGraph;

        private record LaneGraph(int[] order, FlatDagScheduler.Graph graph) {
        }
        private final boolean allMutexFree;
        private final int totalUnits;
        private final long[] islandCostNanos;
        private final long[] anchorChunks;
        private final long[] budgetFingerprints;
        private final String[] budgetLabels;
        private final int[] dispatchOrder;
        private final int[] staticOrder;
        private final ChunkDagPlan[] chunkDagPlans;
        private final java.util.concurrent.atomic.AtomicReferenceArray<java.util.function.BooleanSupplier> chunkDagStealers;
        private int waveRuns;
        private volatile int orderEpoch;

        PreparedWave(String worldId, SuperIsland[] islands, Long2IntOpenHashMap declaredOwner,
                     boolean allMutexFree, int totalUnits) {
            this(worldId, islands, declaredOwner, allMutexFree, totalUnits, null, null);
        }

        private PreparedWave(String worldId, SuperIsland[] islands, Long2IntOpenHashMap ignoredDeclaredOwner,
                             boolean allMutexFree, int totalUnits,
                             ChunkDagPlan[] prebuiltPlans, long[] prebuiltCosts) {
            this.worldId = worldId;
            this.islands = islands;
            this.allMutexFree = allMutexFree;
            this.totalUnits = totalUnits;
            int n = islands.length;
            this.islandCostNanos = prebuiltCosts != null && prebuiltCosts.length == n
                ? prebuiltCosts : new long[n];
            this.anchorChunks = new long[n];
            this.budgetFingerprints = new long[n];
            this.budgetLabels = new String[n];
            this.dispatchOrder = new int[n];
            this.staticOrder = buildStaticIslandOrder(islands);
            boolean hasSeededCosts = false;
            ChunkDagPlan[] plans = null;
            int totalChunks = 0;
            for (int i = 0; i < n; i++) {
                this.dispatchOrder[i] = i;
                if (this.islandCostNanos[i] > 0L) {
                    hasSeededCosts = true;
                }
                this.anchorChunks[i] = islands[i].anchorChunk();
                this.budgetFingerprints[i] = islands[i].budgetFingerprint();
                this.budgetLabels[i] = islands[i].budgetLabel();
                totalChunks += islands[i].footprintChunks().size();
                ChunkDagPlan plan = (prebuiltPlans != null && i < prebuiltPlans.length)
                    ? prebuiltPlans[i] : buildChunkDagPlan(worldId, islands[i]);
                if (plan != null) {
                    if (plans == null) {
                        plans = new ChunkDagPlan[n];
                    }
                    plans[i] = plan;
                }
            }
            if (hasSeededCosts && n >= 2) {
                for (int i = 1; i < n; i++) {
                    int keyIdx = this.dispatchOrder[i];
                    long keyCost = this.islandCostNanos[keyIdx];
                    int keyUnits = islands[keyIdx].units().size();
                    int j = i - 1;
                    while (j >= 0) {
                        int prevIdx = this.dispatchOrder[j];
                        long prevCost = this.islandCostNanos[prevIdx];
                        if (prevCost > keyCost
                            || (prevCost == keyCost && islands[prevIdx].units().size() >= keyUnits)) {
                            break;
                        }
                        this.dispatchOrder[j + 1] = prevIdx;
                        j--;
                    }
                    this.dispatchOrder[j + 1] = keyIdx;
                }
            }
            this.chunkDagPlans = plans;
            this.chunkDagStealers = plans != null
                ? new java.util.concurrent.atomic.AtomicReferenceArray<>(n) : null;
            if (n > 1) {
                Long2IntOpenHashMap ownerMap = new Long2IntOpenHashMap(Math.max(16, totalChunks));
                ownerMap.defaultReturnValue(-1);
                it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> multi = null;
                for (int i = 0; i < n; i++) {
                    var it = islands[i].footprintChunks().iterator();
                    while (it.hasNext()) {
                        long ck = it.nextLong();
                        int prev = ownerMap.get(ck);
                        if (prev == -1) {
                            ownerMap.put(ck, i);
                        } else if (prev != i) {
                            if (prev != ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                                if (multi == null) {
                                    multi = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(32);
                                }
                                it.unimi.dsi.fastutil.ints.IntArrayList list =
                                    new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                                list.add(prev);
                                list.add(i);
                                multi.put(ck, list);
                                ownerMap.put(ck, ModWaveScope.WaveClaimBoard.MULTI_OWNER);
                            } else {
                                multi.get(ck).add(i);
                            }
                        }
                    }
                }
                this.declaredOwner = ownerMap;
                if (multi != null && !multi.isEmpty()) {
                    it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<int[]> compact =
                        new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(multi.size());
                    var mit = multi.long2ObjectEntrySet().fastIterator();
                    while (mit.hasNext()) {
                        var entry = mit.next();
                        compact.put(entry.getLongKey(), entry.getValue().toIntArray());
                    }
                    this.sharedChunkOwners = compact;
                    this.islandConflictGraph = buildIslandConflictGraph(islands, compact);
                } else {
                    this.sharedChunkOwners = null;
                    this.islandConflictGraph = null;
                }
            } else {
                this.declaredOwner = null;
                this.sharedChunkOwners = null;
                this.islandConflictGraph = null;
            }
        }

        /** Incrementally recomposes a {@link PreparedWave} by preserving untouched clean islands
         * (including their prebuilt chunk-DAG plans and learned EWMA costs) and partitioning only
         * {@code dirtyUnits}. */
        public static PreparedWave recompose(String worldId, PreparedWave previous,
                                             boolean[] keepPreviousIsland,
                                             List<WorkUnit> dirtyUnits) {
            if (previous == null || keepPreviousIsland == null) {
                return prepareWave(worldId, dirtyUnits);
            }
            SuperIsland[] prevIslands = previous.islands;
            int keptCount = 0;
            int keptUnits = 0;
            for (int i = 0, n = Math.min(prevIslands.length, keepPreviousIsland.length); i < n; i++) {
                if (keepPreviousIsland[i]) {
                    keptCount++;
                    keptUnits += prevIslands[i].units().size();
                }
            }
            PreparedWave dirtyWave = (dirtyUnits != null && !dirtyUnits.isEmpty())
                ? prepareWave(worldId, dirtyUnits) : null;
            if (keptCount == 0) {
                return dirtyWave;
            }
            int dirtyCount = dirtyWave != null ? dirtyWave.islands.length : 0;
            int totalIslands = keptCount + dirtyCount;
            if (totalIslands == 0) {
                return null;
            }
            SuperIsland[] merged = new SuperIsland[totalIslands];
            ChunkDagPlan[] mergedPlans = new ChunkDagPlan[totalIslands];
            long[] mergedCosts = new long[totalIslands];
            int cursor = 0;
            boolean allMutexFree = true;
            for (int i = 0, n = Math.min(prevIslands.length, keepPreviousIsland.length); i < n; i++) {
                if (!keepPreviousIsland[i]) {
                    continue;
                }
                SuperIsland isl = prevIslands[i];
                merged[cursor] = isl.islandId() == cursor ? isl
                    : new SuperIsland(cursor, isl.units(), isl.processMutexKeys(),
                        isl.footprintChunks(), isl.primaryFootprintKey(),
                        isl.primaryCircuitGroup(), isl.primaryTier());
                ChunkDagPlan prior = previous.chunkDagPlan(i);
                mergedPlans[cursor] = prior == null ? null : new ChunkDagPlan(prior);
                mergedCosts[cursor] = previous.islandCostNanos[i];
                if (isl.processMutexKeys().length > 0) {
                    allMutexFree = false;
                }
                cursor++;
            }
            if (dirtyWave != null) {
                SuperIsland[] dIslands = dirtyWave.islands;
                for (int i = 0; i < dirtyCount; i++) {
                    SuperIsland isl = dIslands[i];
                    merged[cursor] = isl.islandId() == cursor ? isl
                        : new SuperIsland(cursor, isl.units(), isl.processMutexKeys(),
                            isl.footprintChunks(), isl.primaryFootprintKey(),
                            isl.primaryCircuitGroup(), isl.primaryTier());
                    mergedPlans[cursor] = dirtyWave.chunkDagPlan(i);
                    mergedCosts[cursor] = dirtyWave.islandCostNanos[i];
                    if (isl.processMutexKeys().length > 0) {
                        allMutexFree = false;
                    }
                    cursor++;
                }
            }
            int totalUnits = keptUnits + (dirtyWave != null ? dirtyWave.totalUnits : 0);
            String resolvedWorld = worldId != null ? worldId : previous.worldId;
            return new PreparedWave(resolvedWorld, merged, null, allMutexFree,
                totalUnits, mergedPlans, mergedCosts);
        }

        ChunkDagPlan chunkDagPlan(int islandIdx) {
            return chunkDagPlans != null && islandIdx >= 0 && islandIdx < chunkDagPlans.length
                ? chunkDagPlans[islandIdx] : null;
        }

        /** Returns true when {@code islandIdx} has a precomputed chunk-neighborhood DAG plan. */
        public boolean hasChunkDagPlan(int islandIdx) {
            return chunkDagPlan(islandIdx) != null;
        }

        /** Returns true when at least one island in this wave has a chunk-neighborhood DAG plan. */
        public boolean hasAnyChunkDagPlan() {
            return chunkDagPlans != null;
        }

        /** Number of chunk shards in {@code islandIdx}'s chunk-DAG plan, or 0 when absent. */
        public int chunkDagShardCount(int islandIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null ? plan.chunkShards.length : 0;
        }

        /** Chunk-neighborhood dependency graph for {@code islandIdx}, or null when absent. */
        public FlatDagScheduler.Graph chunkDagGraph(int islandIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null ? plan.graph : null;
        }

        /** Chunk keys corresponding to each chunk-DAG shard of {@code islandIdx}, or null. */
        public long[] chunkDagKeys(int islandIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null ? plan.chunkKeys : null;
        }

        /** Write radius (0, 1, or 2+) of shard {@code shardIdx} inside {@code islandIdx}'s chunk-DAG plan. */
        public int chunkDagShardRadius(int islandIdx, int shardIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null && shardIdx >= 0 && shardIdx < plan.shardRadii.length
                ? plan.shardRadii[shardIdx] : 1;
        }

        /** Forks a strict sub-shard scope matching the exact conflict box of {@code shardIdx}. */
        public ModWaveScope forkChunkDagSubShard(ModWaveScope parent, int islandIdx, int shardIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null ? plan.forkScope(parent, shardIdx) : parent.forkSubShard();
        }

        /** Records EWMA elapsed time for a single chunk-DAG shard to guide greedy recoloring. */
        public void recordShardCostExternal(int islandIdx, int shardIdx, long elapsedNanos) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            if (plan != null) {
                plan.recordShardCost(shardIdx, elapsedNanos);
            }
        }

        /** Returns true when {@code islandIdx}'s chunk-DAG plan has non-empty post-DAG tail units. */
        public boolean chunkDagHasTail(int islandIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null && plan.tailUnits != null && plan.tailUnits.length > 0;
        }

        /** Units assigned to chunk shard {@code shardIdx} of {@code islandIdx}, or null. */
        public WorkUnit[] chunkDagShardUnits(int islandIdx, int shardIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null && shardIdx >= 0 && shardIdx < plan.chunkShards.length
                ? plan.chunkShards[shardIdx] : null;
        }

        /** Post-DAG tail units for {@code islandIdx}, or null when absent. */
        public WorkUnit[] chunkDagTailUnits(int islandIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            return plan != null ? plan.tailUnits : null;
        }

        /** Returns true when chunk shard {@code shardIdx} of {@code islandIdx} overlaps any
         * post-DAG tail unit within their combined chunk halos. */
        public boolean chunkDagShardOverlapsTail(int islandIdx, int shardIdx) {
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            if (plan == null || plan.tailUnits == null || plan.tailUnits.length == 0
                    || shardIdx < 0 || shardIdx >= plan.chunkKeys.length) {
                return false;
            }
            long shardChunk = plan.chunkKeys[shardIdx];
            int sx = ChunkPos.getX(shardChunk);
            int sz = ChunkPos.getZ(shardChunk);
            int sMinX = plan.boxMinCx != null && shardIdx < plan.boxMinCx.length ? plan.boxMinCx[shardIdx] : sx;
            int sMaxX = plan.boxMaxCx != null && shardIdx < plan.boxMaxCx.length ? plan.boxMaxCx[shardIdx] : sx;
            int sMinZ = plan.boxMinCz != null && shardIdx < plan.boxMinCz.length ? plan.boxMinCz[shardIdx] : sz;
            int sMaxZ = plan.boxMaxCz != null && shardIdx < plan.boxMaxCz.length ? plan.boxMaxCz[shardIdx] : sz;
            int sR = plan.shardRadii != null && shardIdx < plan.shardRadii.length ? plan.shardRadii[shardIdx] : 1;
            for (int i = 0; i < plan.tailUnits.length; i++) {
                WorkUnit u = plan.tailUnits[i];
                int reach = Math.max(1, sR) + Math.max(1, u.haloRadius());
                long[] unitChunks = u.initialChunks();
                for (int c = 0; c < unitChunks.length; c++) {
                    int ux = ChunkPos.getX(unitChunks[c]);
                    int uz = ChunkPos.getZ(unitChunks[c]);
                    if (ux >= sMinX - reach && ux <= sMaxX + reach && uz >= sMinZ - reach && uz <= sMaxZ + reach) {
                        return true;
                    }
                }
            }
            if (plan.tailExtraChunks != null) {
                int extraReach = Math.max(1, sR);
                for (int c = 0; c < plan.tailExtraChunks.length; c++) {
                    int ux = ChunkPos.getX(plan.tailExtraChunks[c]);
                    int uz = ChunkPos.getZ(plan.tailExtraChunks[c]);
                    if (ux >= sMinX - extraReach && ux <= sMaxX + extraReach
                            && uz >= sMinZ - extraReach && uz <= sMaxZ + extraReach) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Returns true when any post-DAG tail unit of {@code islandIdx} overlaps {@code chunks}
         * within its halo radius plus one chunk. */
        public boolean chunkDagTailOverlaps(int islandIdx, LongOpenHashSet chunks) {
            if (chunks == null || chunks.isEmpty()) {
                return false;
            }
            ChunkDagPlan plan = chunkDagPlan(islandIdx);
            if (plan == null || plan.tailUnits == null || plan.tailUnits.length == 0) {
                return false;
            }
            for (int i = 0; i < plan.tailUnits.length; i++) {
                WorkUnit u = plan.tailUnits[i];
                int checkR = Math.max(1, u.haloRadius() + 1);
                long[] unitChunks = u.initialChunks();
                for (int c = 0; c < unitChunks.length; c++) {
                    if (chunkOverlapsSetWithinRadius(unitChunks[c], chunks, checkR)) {
                        return true;
                    }
                }
            }
            if (plan.tailExtraChunks != null) {
                for (int c = 0; c < plan.tailExtraChunks.length; c++) {
                    if (chunkOverlapsSetWithinRadius(plan.tailExtraChunks[c], chunks, 1)) {
                        return true;
                    }
                }
            }
            return false;
        }

        void setChunkDagStealer(int islandIdx, java.util.function.BooleanSupplier stealer) {
            if (chunkDagStealers != null && islandIdx >= 0 && islandIdx < chunkDagStealers.length()) {
                chunkDagStealers.set(islandIdx, stealer);
            }
        }

        /** Steals and executes one ready chunk node from any active chunk-DAG island in this wave. */
        public boolean tryStealChunkDagShard() {
            if (chunkDagStealers == null) {
                return false;
            }
            for (int i = 0, n = chunkDagStealers.length(); i < n; i++) {
                java.util.function.BooleanSupplier stealer = chunkDagStealers.get(i);
                if (stealer != null && stealer.getAsBoolean()) {
                    return true;
                }
            }
            return false;
        }

        public int islandCount() {
            return islands.length;
        }

        public int totalUnits() {
            return totalUnits;
        }

        /** Returns true when {@code chunkKey} is declared by any island in this prepared wave. */
        public boolean ownsChunk(long chunkKey) {
            if (declaredOwner != null) {
                return declaredOwner.get(chunkKey) != -1;
            }
            return islands.length == 1 && islands[0].footprintChunks().contains(chunkKey);
        }

        /** Returns true when any chunk within {@code radius} Chebyshev chunks of {@code chunkKey} is owned. */
        public boolean ownsChunkWithinRadius(long chunkKey, int radius) {
            if (radius <= 0) {
                return ownsChunk(chunkKey);
            }
            int cx = ChunkPos.getX(chunkKey);
            int cz = ChunkPos.getZ(chunkKey);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (ownsChunk(ChunkPos.asLong(cx + dx, cz + dz))) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Returns the island index owning {@code chunkKey}, {@link ModWaveScope.WaveClaimBoard#MULTI_OWNER}
         * when shared by multiple conflict-ordered islands, or -1 when unclaimed. */
        public int ownerIslandOf(long chunkKey) {
            if (declaredOwner != null) {
                return declaredOwner.get(chunkKey);
            }
            return islands.length == 1 && islands[0].footprintChunks().contains(chunkKey) ? 0 : -1;
        }

        /** Invokes {@code consumer} for every island index that declares {@code chunkKey}. */
        public void forEachOwnerIsland(long chunkKey, java.util.function.IntConsumer consumer) {
            if (declaredOwner != null) {
                int owner = declaredOwner.get(chunkKey);
                if (owner >= 0) {
                    consumer.accept(owner);
                } else if (owner == ModWaveScope.WaveClaimBoard.MULTI_OWNER && sharedChunkOwners != null) {
                    int[] owners = sharedChunkOwners.get(chunkKey);
                    if (owners != null) {
                        for (int i = 0; i < owners.length; i++) {
                            consumer.accept(owners[i]);
                        }
                    }
                }
                return;
            }
            if (islands.length == 1 && islands[0].footprintChunks().contains(chunkKey)) {
                consumer.accept(0);
            }
        }

        FlatDagScheduler.Graph laneGraph(int[] order) {
            LaneGraph cached = cachedLaneGraph;
            if (cached != null && Arrays.equals(cached.order, order)) {
                return cached.graph;
            }
            // The host sorts dispatchOrder in place after a barrier. Never retain that live array.
            int[] snapshot = order.clone();
            var from = new IntArrayList(islands.length * 2);
            var to = new IntArrayList(islands.length * 2);
            appendLaneConflictEdges(snapshot, 0, from, to);
            var graph = FlatDagScheduler.Graph.build(islands.length, from.elements(), to.elements(), from.size());
            cachedLaneGraph = new LaneGraph(snapshot, graph);
            return graph;
        }

        /**
         * Appends adjacent lane pairs in the supplied order,
         * emitting node IDs indexed directly by island ID ({@code base + islandIdx}) for regional DAGs.
         */
        public void appendLaneConflictEdgesByIslandId(int[] lptOrder, int base, IntArrayList from, IntArrayList to) {
            int n = islands.length;
            if (n < 2) {
                return;
            }
            int[] order = (lptOrder != null && lptOrder.length == n) ? lptOrder : null;
            long remaining = 0;
            for (SuperIsland island : islands) {
                remaining += island.footprintChunks().size();
            }
            boolean indexed = n > 8 && remaining <= 2L * declaredOwner.size();
            int[] rank = indexed && order != null ? new int[n] : null;
            if (rank != null) {
                for (int i = 0; i < n; i++) {
                    rank[order[i]] = i;
                }
            }
            BitSet targets = indexed ? new BitSet(n) : null;
            java.util.function.IntConsumer mark = owner -> targets.set(rank == null ? owner : rank[owner]);
            for (int a = 0; a < n - 1; a++) {
                int islandA = order == null ? a : order[a];
                LongOpenHashSet chunks = islands[islandA].footprintChunks();
                remaining -= chunks.size();
                if (remaining == 0) {
                    break;
                }
                if (!indexed || chunks.size() >= remaining) {
                    for (int b = a + 1; b < n; b++) {
                        int islandB = order == null ? b : order[b];
                        if (footprintsOverlapWithinOne(chunks, islands[islandB].footprintChunks())) {
                            from.add(base + islandA);
                            to.add(base + islandB);
                        }
                    }
                    continue;
                }
                targets.clear();
                var iterator = chunks.iterator();
                while (iterator.hasNext()) {
                    long chunk = iterator.nextLong();
                    int x = ChunkPos.getX(chunk);
                    int z = ChunkPos.getZ(chunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            forEachOwnerIsland(ChunkPos.asLong(x + dx, z + dz), mark);
                        }
                    }
                }
                for (int b = targets.nextSetBit(a + 1); b >= 0; b = targets.nextSetBit(b + 1)) {
                    int islandB = order == null ? b : order[b];
                    from.add(base + islandA);
                    to.add(base + islandB);
                }
            }
        }

        /**
         * Appends adjacent lane pairs in dispatch order.
         *
         * <p>Regional graphs pass a null order because their lane nodes use island indices directly.
         * Each source emits its destinations once in ascending order, including shared chunks.
         */
        public void appendLaneConflictEdges(int[] order, int base, IntArrayList from, IntArrayList to) {
            int n = islands.length;
            if (n < 2) {
                return;
            }
            long remaining = 0;
            for (SuperIsland island : islands) {
                remaining += island.footprintChunks().size();
            }
            // Direct comparisons can stop at the first hit on small or heavily overlapping waves.
            boolean indexed = n > 8 && remaining <= 2L * declaredOwner.size();
            int[] rank = indexed && order != null ? new int[n] : null;
            if (rank != null) {
                for (int i = 0; i < n; i++) {
                    rank[order[i]] = i;
                }
            }
            BitSet targets = indexed ? new BitSet(n) : null;
            java.util.function.IntConsumer mark = owner -> targets.set(rank == null ? owner : rank[owner]);
            for (int a = 0; a < n - 1; a++) {
                LongOpenHashSet chunks = islands[order == null ? a : order[a]].footprintChunks();
                remaining -= chunks.size();
                if (remaining == 0) {
                    break;
                }
                // A large network can dwarf all other footprints. Scan the smaller side in that case.
                if (!indexed || chunks.size() >= remaining) {
                    for (int b = a + 1; b < n; b++) {
                        SuperIsland other = islands[order == null ? b : order[b]];
                        if (footprintsOverlapWithinOne(chunks, other.footprintChunks())) {
                            from.add(base + a);
                            to.add(base + b);
                        }
                    }
                    continue;
                }
                targets.clear();
                var iterator = chunks.iterator();
                while (iterator.hasNext()) {
                    long chunk = iterator.nextLong();
                    int x = ChunkPos.getX(chunk);
                    int z = ChunkPos.getZ(chunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            forEachOwnerIsland(ChunkPos.asLong(x + dx, z + dz), mark);
                        }
                    }
                }
                for (int b = targets.nextSetBit(a + 1); b >= 0; b = targets.nextSetBit(b + 1)) {
                    from.add(base + a);
                    to.add(base + b);
                }
            }
        }

        /** Returns true when two or more bounded islands share boundary footprint chunks and
         * require directed inter-island conflict edges in the flat DAG. */
        public boolean hasIslandConflictGraph() {
            FlatDagScheduler.Graph cg = this.islandConflictGraph;
            return cg != null && cg.edgeCount() > 0;
        }

        /** Returns the acyclic inter-island footprint conflict graph, or null when islands are disjoint. */
        public FlatDagScheduler.Graph islandConflictGraph() {
            return this.islandConflictGraph;
        }

        public SuperIsland[] islands() {
            return islands;
        }

        public Long2IntOpenHashMap declaredOwnerMap() {
            return declaredOwner;
        }

        public boolean allMutexFree() {
            return allMutexFree;
        }

        public int[] dispatchOrderSnapshot() {
            return dispatchOrder.clone();
        }

        /** Independent copy of the canonical order used for lane dependencies. */
        public int[] staticOrderSnapshot() {
            return staticOrder.clone();
        }

        public void recordIslandCostExternal(int islandIdx, long elapsedNanos) {
            recordIslandCost(islandIdx, elapsedNanos);
        }

        public void refreshOrderExternal(String resolvedWorld, ModDomain.Kind domain) {
            refreshOrderAndSnapshot(resolvedWorld, domain);
        }

        /** Version of the cost-sorted dispatch order. Lane dependency order is fixed. */
        public int orderEpoch() {
            return orderEpoch;
        }

        /** Returns a filtered wave retaining only islands admitted by {@code activeMask}, or null if empty. */
        public PreparedWave filterByMask(boolean[] activeMask) {
            if (activeMask == null) {
                return this;
            }
            return recompose(worldId, this, activeMask, null);
        }

        /** Selects active BlockEntity islands under safe-point region budgeting; returns null when all run. */
        public boolean[] selectActiveIslands(String resolvedWorld, long tickSeq, int workerCount) {
            return selectActiveIslands(resolvedWorld, tickSeq, workerCount,
                RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY);
        }

        /** Selects active islands for {@code budgetDomain} under safe-point region budgeting. */
        public boolean[] selectActiveIslands(String resolvedWorld, long tickSeq, int workerCount,
                                             int budgetDomain) {
            return RegionBudgetScheduler.selectActiveIslands(resolvedWorld, budgetDomain, tickSeq,
                islands.length, anchorChunks, budgetFingerprints, budgetLabels, islandCostNanos, workerCount);
        }

        /** Selects active L1_LANE islands under single-core wall-clock budgeting while unconditionally
         * exempting Create train/signal lanes so railway signaling never skips frames. */
        public boolean[] selectActiveLaneIslands(String resolvedWorld, long tickSeq, int budgetDomain) {
            int laneDomain = RegionBudgetScheduler.laneDomainOf(budgetDomain);
            boolean[] mask = RegionBudgetScheduler.selectActiveIslands(resolvedWorld, laneDomain, tickSeq,
                islands.length, anchorChunks, budgetFingerprints, budgetLabels, islandCostNanos, 1);
            if (mask == null) {
                return null;
            }
            boolean anySkipped = false;
            for (int i = 0; i < islands.length; i++) {
                if (!mask[i] && isExemptTrainLane(islands[i])) {
                    mask[i] = true;
                }
                if (!mask[i]) {
                    anySkipped = true;
                }
            }
            return anySkipped ? mask : null;
        }

        private static boolean isExemptTrainLane(SuperIsland isl) {
            if (isl == null) {
                return false;
            }
            String fp = isl.primaryFootprintKey();
            if (fp != null && (fp.contains("create:trains") || fp.contains("create:train"))) {
                return true;
            }
            String cg = isl.primaryCircuitGroup();
            if (cg != null && cg.contains("com.simibubi.create.content.trains.")) {
                return true;
            }
            for (String mk : isl.processMutexKeys()) {
                if (mk != null && mk.contains("create:trains")) {
                    return true;
                }
            }
            return false;
        }

        StaticUnifiedGraph getOrBuildUnifiedGraph(PreparedWave laneWave) {
            StaticUnifiedGraph cached = this.cachedUnifiedGraph;
            if (cached != null && cached.matches(this, laneWave)) {
                return cached;
            }
            StaticUnifiedGraph built = buildStaticUnifiedGraph(this, laneWave);
            this.cachedUnifiedGraph = built;
            return built;
        }

        /** Counts total units belonging to islands admitted by {@code activeMask} (all when null). */
        public int executedUnitCount(boolean[] activeMask) {
            if (activeMask == null) {
                return totalUnits;
            }
            int sum = 0;
            for (int i = 0; i < islands.length; i++) {
                if (activeMask[i]) {
                    sum += islands[i].units().size();
                }
            }
            return sum;
        }

        public long islandCostNanos(int islandIdx) {
            return islandIdx >= 0 && islandIdx < islandCostNanos.length ? islandCostNanos[islandIdx] : 0L;
        }

        void recordIslandCost(int islandIdx, long elapsedNanos) {
            long clamped = Math.max(1L, elapsedNanos);
            long prev = islandCostNanos[islandIdx];
            islandCostNanos[islandIdx] = prev == 0L ? clamped : ((prev * 7L + clamped) >>> 3);
        }

        int[] dispatchOrder() {
            return dispatchOrder;
        }

        /** Re-sorts {@code dispatchOrder} by EWMA execution cost descending (LPT) on the host thread
         * after a wave barrier and optionally publishes the heaviest island diagnostic snapshot. */
        void refreshOrderAndSnapshot(String resolvedWorld, ModDomain.Kind domain) {
            int n = islands.length;
            if (n < 1) {
                return;
            }
            int run = ++waveRuns;
            if (run != 1 && (run & 15) != 0) {
                return;
            }
            boolean layoutChanged = false;
            if (n >= 2) {
                // Insertion sort on dispatchOrder (typically <= 100 islands): zero allocation.
                for (int i = 1; i < n; i++) {
                    int keyIdx = dispatchOrder[i];
                    long keyCost = islandCostNanos[keyIdx];
                    int keyUnits = islands[keyIdx].units().size();
                    int j = i - 1;
                    while (j >= 0) {
                        int prevIdx = dispatchOrder[j];
                        long prevCost = islandCostNanos[prevIdx];
                        if (prevCost > keyCost
                            || (prevCost == keyCost && islands[prevIdx].units().size() >= keyUnits)) {
                            break;
                        }
                        dispatchOrder[j + 1] = prevIdx;
                        j--;
                    }
                    if (j + 1 != i) layoutChanged = true;
                    dispatchOrder[j + 1] = keyIdx;
                }
            }
            // Keep conflict edge orientations (islandConflictGraph and ChunkDagPlan) static so
            // coupled tick-sensitive block entities never flip cross-tick execution order.
            if (layoutChanged) this.orderEpoch++;
            if (domain == ModDomain.Kind.ENTITY && resolvedWorld != null) {
                persistEntityIslandEwmas(resolvedWorld, budgetFingerprints, islandCostNanos, n);
            }
            long totalNanos = 0L;
            for (int i = 0; i < n; i++) {
                totalNanos += islandCostNanos[i];
            }
            if (totalNanos <= 0L) {
                return;
            }
            int topIdx = dispatchOrder[0];
            SuperIsland top = islands[topIdx];
            long sumX = 0L;
            long sumZ = 0L;
            int chunks = top.footprintChunks().size();
            var it = top.footprintChunks().iterator();
            while (it.hasNext()) {
                long ck = it.nextLong();
                sumX += ChunkPos.getX(ck);
                sumZ += ChunkPos.getZ(ck);
            }
            int centerX = chunks > 0 ? (int) ((sumX * 16L) / chunks + 8L) : 0;
            int centerZ = chunks > 0 ? (int) ((sumZ * 16L) / chunks + 8L) : 0;
            String label = top.primaryFootprintKey() != null && !top.primaryFootprintKey().isEmpty()
                ? top.primaryFootprintKey() : top.primaryCircuitGroup();
            HeaviestIsland snap = new HeaviestIsland(resolvedWorld, domain, label,
                top.units().size(), chunks, centerX, centerZ,
                islandCostNanos[topIdx], totalNanos, n, hasChunkDagPlan(topIdx));
            publishHeaviestIsland(domain, snap);
        }
    }

    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }
    };

    private static final Comparator<SuperIsland> LARGEST_FIRST =
        (a, b) -> Integer.compare(b.units().size(), a.units().size());

    private static final AtomicLong WAVES_EXECUTED = new AtomicLong();
    private static final AtomicLong ISLANDS_EXECUTED = new AtomicLong();
    private static final AtomicLong UNITS_EXECUTED = new AtomicLong();
    private static final AtomicLong ISOLATED_FAILURES = new AtomicLong();
    private static final AtomicLong CROSS_ISLAND_CONFLICTS = new AtomicLong();
    private static final long HEAVIEST_STALE_NANOS = 5_000_000_000L;
    private static final int ENTITY_EWMA_CACHE_MAX = 4096;
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<Long, Long>>
        ENTITY_ISLAND_EWMA_BY_WORLD = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile HeaviestIsland heaviestBlockEntityIsland;
    private static volatile long heaviestBlockEntityUpdatedNanos;
    private static volatile HeaviestIsland heaviestEntityIsland;
    private static volatile long heaviestEntityUpdatedNanos;

    private static long[] seedEntityIslandCosts(String worldId, SuperIsland[] ordered) {
        if (worldId == null || ordered.length == 0) {
            return null;
        }
        var map = ENTITY_ISLAND_EWMA_BY_WORLD.get(worldId);
        if (map == null || map.isEmpty()) {
            return null;
        }
        long[] seeded = null;
        for (int i = 0; i < ordered.length; i++) {
            Long ewma = map.get(ordered[i].budgetFingerprint());
            if (ewma != null && ewma > 0L) {
                if (seeded == null) {
                    seeded = new long[ordered.length];
                }
                seeded[i] = ewma;
            }
        }
        return seeded;
    }

    private static void persistEntityIslandEwmas(String worldId, long[] fingerprints,
                                                 long[] costs, int n) {
        var map = ENTITY_ISLAND_EWMA_BY_WORLD.computeIfAbsent(worldId,
            ignored -> new java.util.concurrent.ConcurrentHashMap<>(128));
        if (map.size() > ENTITY_EWMA_CACHE_MAX) {
            map.clear();
        }
        for (int i = 0; i < n; i++) {
            long c = costs[i];
            if (c > 0L) {
                map.put(fingerprints[i], c);
            }
        }
    }

    private static void publishHeaviestIsland(ModDomain.Kind domain, HeaviestIsland snap) {
        long now = System.nanoTime();
        if (domain == ModDomain.Kind.BLOCK_ENTITY) {
            HeaviestIsland prev = heaviestBlockEntityIsland;
            boolean sameTarget = prev != null
                && java.util.Objects.equals(prev.worldId(), snap.worldId())
                && java.util.Objects.equals(prev.label(), snap.label());
            if (prev == null || sameTarget
                || snap.emaNanos() >= prev.emaNanos()
                || (now - heaviestBlockEntityUpdatedNanos) >= HEAVIEST_STALE_NANOS) {
                heaviestBlockEntityIsland = snap;
                heaviestBlockEntityUpdatedNanos = now;
            }
        } else if (domain == ModDomain.Kind.ENTITY) {
            HeaviestIsland prev = heaviestEntityIsland;
            boolean sameTarget = prev != null
                && java.util.Objects.equals(prev.worldId(), snap.worldId())
                && java.util.Objects.equals(prev.label(), snap.label());
            if (prev == null || sameTarget
                || snap.emaNanos() >= prev.emaNanos()
                || (now - heaviestEntityUpdatedNanos) >= HEAVIEST_STALE_NANOS) {
                heaviestEntityIsland = snap;
                heaviestEntityUpdatedNanos = now;
            }
        }
    }
    private ModTopologyWaveRuntime() {
    }

    /** Services one iteration of the shared cooperative pump. */
    public static void pumpCooperativeHostOnce() {
        CooperativeWait.pumpOnce();
    }

    /** Returns the latest heaviest-island diagnostic snapshot for {@code domain}, or null. */
    public static HeaviestIsland heaviestIsland(ModDomain.Kind domain) {
        if (domain == ModDomain.Kind.BLOCK_ENTITY) {
            return heaviestBlockEntityIsland;
        }
        if (domain == ModDomain.Kind.ENTITY) {
            return heaviestEntityIsland;
        }
        return null;
    }

    /** Partitions {@code units} into disjoint {@link SuperIsland}s in O(N) using a dual-key
     * union-find over {@code topologyKey} and expanded {@code Adaptive ChunkFootprint} for bounded
     * tiers, while keeping distinct {@code L1_LANE} mutex groups as independent islands so they
     * never glue together via shared chunks into one serialized super-island. */
    public static List<SuperIsland> partitionUnits(List<WorkUnit> units) {
        int n = units == null ? 0 : units.size();
        if (n == 0) {
            return List.of();
        }
        Map<String, List<WorkUnit>> separateLanes = null;
        List<WorkUnit> boundedOnly = null;
        for (int i = 0; i < n; i++) {
            WorkUnit u = units.get(i);
            if (u.tier() == ModDomain.Tier.L1_LANE) {
                if (separateLanes == null) {
                    separateLanes = new java.util.LinkedHashMap<>(8);
                    if (i > 0) {
                        boundedOnly = new ArrayList<>(n);
                        for (int k = 0; k < i; k++) {
                            boundedOnly.add(units.get(k));
                        }
                    }
                }
                String laneKey = u.processMutexKey() != null && !u.processMutexKey().isEmpty()
                    ? u.processMutexKey()
                    : (u.topologyKey() != null && !u.topologyKey().isEmpty()
                        ? u.topologyKey() : u.circuitGroup());
                separateLanes.computeIfAbsent(laneKey, ignored -> new ArrayList<>(16)).add(u);
            } else if (separateLanes != null) {
                if (boundedOnly == null) {
                    boundedOnly = new ArrayList<>(n);
                }
                boundedOnly.add(u);
            }
        }
        if (separateLanes != null) {
            List<SuperIsland> result = new ArrayList<>(
                (boundedOnly != null ? 8 : 0) + separateLanes.size());
            if (boundedOnly != null && !boundedOnly.isEmpty()) {
                result.addAll(partitionBoundedUnits(boundedOnly));
            }
            for (var entry : separateLanes.entrySet()) {
                List<WorkUnit> group = entry.getValue();
                LongOpenHashSet fp = new LongOpenHashSet(Math.max(4, group.size()));
                Set<String> mset = null;
                String lastWorld = null;
                boolean hasAdaptive = false;
                LongOpenHashSet adaptiveScratch = null;
                for (int i = 0, gn = group.size(); i < gn; i++) {
                    WorkUnit u = group.get(i);
                    long[] seeds = u.initialChunks();
                    int radius = Math.max(0, Math.min(2, u.haloRadius()));
                    if (seeds != null) {
                        for (long ck : seeds) {
                            if (radius == 0) {
                                fp.add(ck);
                            } else {
                                int cx = ChunkPos.getX(ck);
                                int cz = ChunkPos.getZ(ck);
                                for (int dx = -radius; dx <= radius; dx++) {
                                    for (int dz = -radius; dz <= radius; dz++) {
                                        fp.add(ChunkPos.asLong(cx + dx, cz + dz));
                                    }
                                }
                            }
                        }
                    }
                    String uWorld = u.worldId();
                    if (uWorld != null) {
                        if (!uWorld.equals(lastWorld)) {
                            lastWorld = uWorld;
                            hasAdaptive = AdaptiveFootprintRegistry.hasWorld(uWorld);
                        }
                        String aKey = u.adaptiveKey();
                        if (hasAdaptive && !aKey.isEmpty() && !aKey.equals(u.circuitGroup())) {
                            if (adaptiveScratch == null) {
                                adaptiveScratch = new LongOpenHashSet(8);
                            }
                            adaptiveScratch.clear();
                            AdaptiveFootprintRegistry.copyInto(uWorld, aKey, adaptiveScratch);
                            fp.addAll(adaptiveScratch);
                        }
                    }
                    String mk = u.processMutexKey();
                    if (mk != null && !mk.isEmpty()) {
                        if (mset == null) {
                            mset = new LinkedHashSet<>(2);
                        }
                        mset.add(mk);
                    }
                }
                WorkUnit head = group.get(0);
                String fpKey = head.topologyKey() != null && !head.topologyKey().isEmpty()
                    ? head.topologyKey() : head.circuitGroup();
                String[] mutexes = mset == null ? new String[0] : mset.toArray(new String[0]);
                result.add(new SuperIsland(result.size(), group, mutexes, fp,
                    fpKey, head.circuitGroup(), ModDomain.Tier.L1_LANE));
            }
            return result;
        }
        return partitionBoundedUnits(units);
    }

    private static int compareNullableStrings(String a, String b) {
        if (a == b) {
            return 0;
        }
        if (a == null) {
            return -1;
        }
        if (b == null) {
            return 1;
        }
        return a.compareTo(b);
    }

    private static int compareIslandsCanonical(SuperIsland a, SuperIsland b) {
        int cmp = Integer.compare(b.units().size(), a.units().size());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Integer.compare(b.footprintChunks().size(), a.footprintChunks().size());
        if (cmp != 0) {
            return cmp;
        }
        cmp = Long.compare(a.anchorChunk(), b.anchorChunk());
        if (cmp != 0) {
            return cmp;
        }
        cmp = compareNullableStrings(a.primaryFootprintKey(), b.primaryFootprintKey());
        if (cmp != 0) {
            return cmp;
        }
        cmp = compareNullableStrings(a.primaryCircuitGroup(), b.primaryCircuitGroup());
        if (cmp != 0) {
            return cmp;
        }
        return Long.compare(a.budgetFingerprint(), b.budgetFingerprint());
    }

    private static int[] buildStaticIslandOrder(SuperIsland[] islands) {
        int n = islands.length;
        if (n == 0) {
            return new int[0];
        }
        if (n == 1) {
            return new int[]{0};
        }
        Integer[] boxed = new Integer[n];
        for (int i = 0; i < n; i++) {
            boxed[i] = i;
        }
        Arrays.sort(boxed, (a, b) -> {
            int cmp = compareIslandsCanonical(islands[a], islands[b]);
            return cmp != 0 ? cmp : Integer.compare(a, b);
        });
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = boxed[i];
        }
        return out;
    }

    private static FlatDagScheduler.Graph buildIslandConflictGraph(
            SuperIsland[] islands,
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<int[]> sharedChunkOwners) {
        int n = islands.length;
        if (n < 2 || sharedChunkOwners == null || sharedChunkOwners.isEmpty()) {
            return null;
        }
        it.unimi.dsi.fastutil.ints.IntArrayList[] adj = new it.unimi.dsi.fastutil.ints.IntArrayList[n];
        int[] seen = new int[n];
        int seenEpoch = 0;
        var mit = sharedChunkOwners.long2ObjectEntrySet().fastIterator();
        while (mit.hasNext()) {
            int[] owners = mit.next().getValue();
            int len = owners.length;
            for (int a = 0; a < len; a++) {
                int u = owners[a];
                it.unimi.dsi.fastutil.ints.IntArrayList listU = adj[u];
                if (listU == null) {
                    listU = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                    adj[u] = listU;
                }
                for (int b = a + 1; b < len; b++) {
                    int v = owners[b];
                    if (u == v) {
                        continue;
                    }
                    listU.add(v);
                    it.unimi.dsi.fastutil.ints.IntArrayList listV = adj[v];
                    if (listV == null) {
                        listV = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                        adj[v] = listV;
                    }
                    listV.add(u);
                }
            }
        }
        // Deduplicate adjacency lists in O(sum deg) without boxing.
        for (int u = 0; u < n; u++) {
            it.unimi.dsi.fastutil.ints.IntArrayList list = adj[u];
            if (list == null || list.size() <= 1) {
                continue;
            }
            seenEpoch++;
            int w = 0;
            for (int k = 0, m = list.size(); k < m; k++) {
                int v = list.getInt(k);
                if (seen[v] != seenEpoch) {
                    seen[v] = seenEpoch;
                    list.set(w++, v);
                }
            }
            if (w < list.size()) {
                list.size(w);
            }
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> {
            int cmp = compareIslandsCanonical(islands[a], islands[b]);
            return cmp != 0 ? cmp : Integer.compare(a, b);
        });
        int[] color = new int[n];
        Arrays.fill(color, -1);
        int[] usedMark = new int[32];
        int markEpoch = 0;
        for (int oi = 0; oi < n; oi++) {
            int u = order[oi];
            it.unimi.dsi.fastutil.ints.IntArrayList nbrs = adj[u];
            if (nbrs == null || nbrs.isEmpty()) {
                color[u] = 0;
                continue;
            }
            markEpoch++;
            for (int k = 0, m = nbrs.size(); k < m; k++) {
                int cv = color[nbrs.getInt(k)];
                if (cv >= 0) {
                    if (cv >= usedMark.length) {
                        usedMark = Arrays.copyOf(usedMark, Math.max(cv + 1, usedMark.length << 1));
                    }
                    usedMark[cv] = markEpoch;
                }
            }
            int chosen = 0;
            while (chosen < usedMark.length && usedMark[chosen] == markEpoch) {
                chosen++;
            }
            color[u] = chosen;
        }
        it.unimi.dsi.fastutil.ints.IntArrayList from = new it.unimi.dsi.fastutil.ints.IntArrayList(n * 2);
        it.unimi.dsi.fastutil.ints.IntArrayList to = new it.unimi.dsi.fastutil.ints.IntArrayList(n * 2);
        for (int u = 0; u < n; u++) {
            it.unimi.dsi.fastutil.ints.IntArrayList nbrs = adj[u];
            if (nbrs == null) {
                continue;
            }
            int cu = color[u];
            for (int k = 0, m = nbrs.size(); k < m; k++) {
                int v = nbrs.getInt(k);
                if (cu < color[v]) {
                    from.add(u);
                    to.add(v);
                }
            }
        }
        return from.isEmpty() ? null : FlatDagScheduler.Graph.build(n, from.elements(), to.elements(), from.size());
    }

    // Smaller products showed little or no benefit from an additional dependency level.
    private static final int MIN_JOIN_WIDTH = 12;

    /** Appends exact inter-island conflict edges from every exit node of {@code u} to every entry
     * node of {@code v} for each edge {@code u -> v} in {@code prepared.islandConflictGraph()}. */
    public static void appendIslandConflictEdges(PreparedWave prepared,
                                                 int[] islandNodeBase,
                                                 int[] islandTailNode,
                                                 it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom,
                                                 it.unimi.dsi.fastutil.ints.IntArrayList edgeTo) {
        appendIslandConflictEdges(prepared, islandNodeBase, islandTailNode, edgeFrom, edgeTo, -1);
    }

    /** Returns the number of internal join nodes allocated starting at firstJoin.
     *
     * <p>A negative firstJoin preserves the direct-edge representation for existing callers.
     */
    public static int appendIslandConflictEdges(PreparedWave prepared,
                                                 int[] islandNodeBase, int[] islandTailNode,
                                                 it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom,
                                                 it.unimi.dsi.fastutil.ints.IntArrayList edgeTo,
                                                 int firstJoin) {
        FlatDagScheduler.Graph cg = prepared != null ? prepared.islandConflictGraph() : null;
        if (cg == null || cg.edgeCount() == 0) {
            return 0;
        }
        int n = prepared.islandCount();
        int joins = 0;
        for (int u = 0; u < n; u++) {
            int eStart = cg.edgeStart(u);
            int eEnd = cg.edgeEnd(u);
            if (eStart == eEnd) {
                continue;
            }
            int[] exits = collectIslandExitNodes(prepared, u, islandNodeBase, islandTailNode);
            int join = -1;
            for (int e = eStart; e < eEnd; e++) {
                int v = cg.edgeTarget(e);
                int[] entries = collectIslandEntryNodes(prepared, v, islandNodeBase);
                // One join can serve every wide successor of the same source. A tail
                // already provides a single exit. Small products keep their direct order.
                if (firstJoin >= 0 && exits.length >= MIN_JOIN_WIDTH && entries.length >= MIN_JOIN_WIDTH) {
                    if (join < 0) {
                        join = firstJoin + joins++;
                        for (int exit : exits) {
                            edgeFrom.add(exit);
                            edgeTo.add(join);
                        }
                    }
                    for (int entry : entries) {
                        edgeFrom.add(join);
                        edgeTo.add(entry);
                    }
                    continue;
                }
                for (int xi = 0; xi < exits.length; xi++) {
                    int fromNode = exits[xi];
                    for (int yi = 0; yi < entries.length; yi++) {
                        edgeFrom.add(fromNode);
                        edgeTo.add(entries[yi]);
                    }
                }
            }
        }
        return joins;
    }

    private static int[] collectIslandExitNodes(PreparedWave prepared, int islandIdx,
                                                int[] islandNodeBase, int[] islandTailNode) {
        if (islandTailNode != null && islandTailNode[islandIdx] >= 0) {
            return new int[]{islandTailNode[islandIdx]};
        }
        int shards = prepared.chunkDagShardCount(islandIdx);
        if (shards <= 0) {
            return new int[]{islandNodeBase[islandIdx]};
        }
        FlatDagScheduler.Graph sub = prepared.chunkDagGraph(islandIdx);
        int base = islandNodeBase[islandIdx];
        int leafCount = 0;
        for (int s = 0; s < shards; s++) {
            if (sub.isLeaf(s)) {
                leafCount++;
            }
        }
        int[] out = new int[leafCount];
        int k = 0;
        for (int s = 0; s < shards; s++) {
            if (sub.isLeaf(s)) {
                out[k++] = base + s;
            }
        }
        return out;
    }

    private static int[] collectIslandEntryNodes(PreparedWave prepared, int islandIdx,
                                                 int[] islandNodeBase) {
        int shards = prepared.chunkDagShardCount(islandIdx);
        if (shards <= 0) {
            return new int[]{islandNodeBase[islandIdx]};
        }
        int[] roots = prepared.chunkDagGraph(islandIdx).initialReadyNodes();
        int base = islandNodeBase[islandIdx];
        for (int i = 0; i < roots.length; i++) {
            roots[i] += base;
        }
        return roots;
    }

    private static List<SuperIsland> partitionBoundedUnits(List<WorkUnit> units) {
        int n = units.size();
        boolean isEntity = units.get(0).domain() == ModDomain.Kind.ENTITY;
        int maxChunks = isEntity ? MAX_ENTITY_ISLAND_CHUNKS : MAX_BE_ISLAND_CHUNKS;
        int maxUnits = isEntity ? MAX_ENTITY_ISLAND_UNITS : MAX_BE_ISLAND_UNITS;

        HashMap<String, Integer> topoToAtom = new HashMap<>(Math.min(n, 256));
        Long2IntOpenHashMap chunkToAtom = new Long2IntOpenHashMap(Math.min(n, 256));
        chunkToAtom.defaultReturnValue(-1);
        List<List<WorkUnit>> atomUnits = new ArrayList<>(Math.min(n, 128));
        List<LongOpenHashSet> atomFootprints = new ArrayList<>(Math.min(n, 128));
        List<Set<String>> atomMutexes = new ArrayList<>(Math.min(n, 128));
        boolean[] spatialChunkAtom = new boolean[Math.max(16, Math.min(n, 128))];
        LongOpenHashSet adaptiveScratch = new LongOpenHashSet(8);
        String lastAdaptiveWorld = null;
        boolean lastAdaptivePresent = false;
        boolean hasSpatialAtom = false;

        // Phase 1: group by causal topologyKey or primary chunk without transitive halo union-find.
        for (int i = 0; i < n; i++) {
            WorkUnit u = units.get(i);
            String topo = u.topologyKey();
            boolean hasTopo = topo != null && !topo.isEmpty();
            long[] seeds = u.initialChunks();
            int atomIdx;
            if (hasTopo) {
                Integer existing = topoToAtom.get(topo);
                if (existing == null) {
                    atomIdx = atomUnits.size();
                    topoToAtom.put(topo, atomIdx);
                    atomUnits.add(new ArrayList<>(4));
                    atomFootprints.add(new LongOpenHashSet(8));
                    atomMutexes.add(null);
                    if (atomIdx >= spatialChunkAtom.length) {
                        spatialChunkAtom = Arrays.copyOf(spatialChunkAtom, spatialChunkAtom.length << 1);
                    }
                    spatialChunkAtom[atomIdx] = false;
                } else {
                    atomIdx = existing;
                }
            } else {
                long primaryChunk = (seeds != null && seeds.length > 0) ? seeds[0] : Long.MIN_VALUE;
                atomIdx = chunkToAtom.get(primaryChunk);
                if (atomIdx < 0) {
                    atomIdx = atomUnits.size();
                    chunkToAtom.put(primaryChunk, atomIdx);
                    atomUnits.add(new ArrayList<>(4));
                    atomFootprints.add(new LongOpenHashSet(8));
                    atomMutexes.add(null);
                    if (atomIdx >= spatialChunkAtom.length) {
                        spatialChunkAtom = Arrays.copyOf(spatialChunkAtom, spatialChunkAtom.length << 1);
                    }
                    spatialChunkAtom[atomIdx] = true;
                    hasSpatialAtom = true;
                }
            }
            atomUnits.get(atomIdx).add(u);
            String mutex = u.processMutexKey();
            if (mutex != null && !mutex.isEmpty()) {
                spatialChunkAtom[atomIdx] = false;
                Set<String> set = atomMutexes.get(atomIdx);
                if (set == null) {
                    set = new LinkedHashSet<>(2);
                    atomMutexes.set(atomIdx, set);
                }
                set.add(mutex);
            }
            LongOpenHashSet fp = atomFootprints.get(atomIdx);
            int radius = Math.max(0, Math.min(2, u.haloRadius()));
            if (seeds != null) {
                for (long ck : seeds) {
                    if (radius == 0) {
                        fp.add(ck);
                    } else {
                        int cx = ChunkPos.getX(ck);
                        int cz = ChunkPos.getZ(ck);
                        for (int dx = -radius; dx <= radius; dx++) {
                            for (int dz = -radius; dz <= radius; dz++) {
                                fp.add(ChunkPos.asLong(cx + dx, cz + dz));
                            }
                        }
                    }
                }
            }
            String uWorld = u.worldId();
            if (uWorld != null) {
                if (!uWorld.equals(lastAdaptiveWorld)) {
                    lastAdaptiveWorld = uWorld;
                    lastAdaptivePresent = AdaptiveFootprintRegistry.hasWorld(uWorld);
                }
                String aKey = u.adaptiveKey();
                if (lastAdaptivePresent && !aKey.isEmpty() && !aKey.equals(u.circuitGroup())) {
                    adaptiveScratch.clear();
                    AdaptiveFootprintRegistry.copyInto(uWorld, aKey, adaptiveScratch);
                    if (!adaptiveScratch.isEmpty()) {
                        fp.addAll(adaptiveScratch);
                    }
                }
            }
        }

        // Phase 2: zero-bloat subset coalescing for lock-free spatial atoms under hard island caps.
        int atomCount = atomUnits.size();
        boolean[] absorbed = null;
        if (hasSpatialAtom && atomCount >= 2) {
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> chunkIndex =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(atomCount * 2);
            for (int h = 0; h < atomCount; h++) {
                if (atomMutexes.get(h) != null) {
                    continue;
                }
                LongOpenHashSet hFp = atomFootprints.get(h);
                if (hFp.size() > maxChunks || atomUnits.get(h).size() >= maxUnits) {
                    continue;
                }
                var it = hFp.iterator();
                while (it.hasNext()) {
                    long ck = it.nextLong();
                    it.unimi.dsi.fastutil.ints.IntArrayList list = chunkIndex.get(ck);
                    if (list == null) {
                        list = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                        chunkIndex.put(ck, list);
                    }
                    list.add(h);
                }
            }
            for (int s = 0; s < atomCount; s++) {
                if (!spatialChunkAtom[s] || atomMutexes.get(s) != null) {
                    continue;
                }
                if (absorbed != null && absorbed[s]) {
                    continue;
                }
                LongOpenHashSet sFp = atomFootprints.get(s);
                int sSize = sFp.size();
                int sUnits = atomUnits.get(s).size();
                if (sSize == 0 || sSize > maxChunks || sUnits >= maxUnits) {
                    continue;
                }
                long anchor = sFp.iterator().nextLong();
                it.unimi.dsi.fastutil.ints.IntArrayList candidates = chunkIndex.get(anchor);
                if (candidates == null || candidates.size() <= 1) {
                    continue;
                }
                int bestHost = -1;
                int bestSize = Integer.MAX_VALUE;
                for (int k = 0, m = candidates.size(); k < m; k++) {
                    int h = candidates.getInt(k);
                    if (h == s || (absorbed != null && absorbed[h]) || atomMutexes.get(h) != null) {
                        continue;
                    }
                    LongOpenHashSet hFp = atomFootprints.get(h);
                    int hSize = hFp.size();
                    if (hSize < sSize || hSize > maxChunks || hSize >= bestSize) {
                        continue;
                    }
                    if (hSize == sSize && h > s) {
                        continue;
                    }
                    if (atomUnits.get(h).size() + sUnits > maxUnits) {
                        continue;
                    }
                    if (isChunkSubset(sFp, hFp)) {
                        bestHost = h;
                        bestSize = hSize;
                    }
                }
                if (bestHost >= 0) {
                    atomUnits.get(bestHost).addAll(atomUnits.get(s));
                    if (absorbed == null) {
                        absorbed = new boolean[atomCount];
                    }
                    absorbed[s] = true;
                }
            }
        }

        // Phase 2b: same-sector micro-island coalescing for lock-free spatial atoms, strictly below
        // buildChunkDagPlan thresholds (31 BE / 11 ENT) so coalesced bins stay flat single-DAG nodes.
        if (hasSpatialAtom && atomCount >= 2) {
            int microMaxUnits = isEntity ? MICRO_COALESCE_MAX_ENTITY_UNITS : MICRO_COALESCE_MAX_BE_UNITS;
            int microMaxChunks = isEntity ? MICRO_COALESCE_MAX_ENTITY_CHUNKS : MICRO_COALESCE_MAX_BE_CHUNKS;
            it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> sectorBins =
                new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(Math.min(atomCount, 64));
            for (int i = 0; i < atomCount; i++) {
                if ((absorbed != null && absorbed[i]) || !spatialChunkAtom[i] || atomMutexes.get(i) != null) {
                    continue;
                }
                List<WorkUnit> uList = atomUnits.get(i);
                LongOpenHashSet fp = atomFootprints.get(i);
                if (uList.size() >= microMaxUnits || fp.size() >= microMaxChunks) {
                    continue;
                }
                WorkUnit head = uList.get(0);
                long[] seeds = head.initialChunks();
                if (seeds == null || seeds.length == 0) {
                    continue;
                }
                long sectorKey = RegionBudgetScheduler.sectorKeyOfChunk(seeds[0]);
                long binKey = sectorKey ^ (((long) head.tier().ordinal()) * 0x9E3779B97F4A7C15L);
                it.unimi.dsi.fastutil.ints.IntArrayList list = sectorBins.get(binKey);
                if (list == null) {
                    list = new it.unimi.dsi.fastutil.ints.IntArrayList(8);
                    sectorBins.put(binKey, list);
                }
                list.add(i);
            }
            var sit = sectorBins.long2ObjectEntrySet().fastIterator();
            while (sit.hasNext()) {
                it.unimi.dsi.fastutil.ints.IntArrayList grp = sit.next().getValue();
                int gCount = grp.size();
                if (gCount < 2) {
                    continue;
                }
                Integer[] order = new Integer[gCount];
                for (int k = 0; k < gCount; k++) {
                    order[k] = grp.getInt(k);
                }
                Arrays.sort(order, (a, b) -> {
                    long ca = atomUnits.get(a).get(0).initialChunks()[0];
                    long cb = atomUnits.get(b).get(0).initialChunks()[0];
                    int cxCmp = Integer.compare(ChunkPos.getX(ca), ChunkPos.getX(cb));
                    return cxCmp != 0 ? cxCmp : Integer.compare(ChunkPos.getZ(ca), ChunkPos.getZ(cb));
                });
                int hostIdx = order[0];
                List<WorkUnit> hostUnits = atomUnits.get(hostIdx);
                LongOpenHashSet hostFp = atomFootprints.get(hostIdx);
                for (int k = 1; k < gCount; k++) {
                    int candIdx = order[k];
                    List<WorkUnit> candUnits = atomUnits.get(candIdx);
                    LongOpenHashSet candFp = atomFootprints.get(candIdx);
                    if (hostUnits.size() + candUnits.size() <= microMaxUnits
                            && unionSizeBounded(hostFp, candFp, microMaxChunks) <= microMaxChunks) {
                        hostUnits.addAll(candUnits);
                        hostFp.addAll(candFp);
                        if (absorbed == null) {
                            absorbed = new boolean[atomCount];
                        }
                        absorbed[candIdx] = true;
                    } else {
                        hostIdx = candIdx;
                        hostUnits = candUnits;
                        hostFp = candFp;
                    }
                }
            }
        }

        List<SuperIsland> result = new ArrayList<>(atomCount);
        String[] emptyMutex = new String[0];
        for (int i = 0; i < atomCount; i++) {
            if (absorbed != null && absorbed[i]) {
                continue;
            }
            List<WorkUnit> group = atomUnits.get(i);
            WorkUnit head = group.get(0);
            String fpKey = head.topologyKey() != null && !head.topologyKey().isEmpty()
                ? head.topologyKey() : head.circuitGroup();
            Set<String> mset = atomMutexes.get(i);
            String[] mutexes = mset == null ? emptyMutex : mset.toArray(new String[0]);
            result.add(new SuperIsland(result.size(), group, mutexes, atomFootprints.get(i),
                fpKey, head.circuitGroup(), head.tier()));
        }
        return result;
    }

    private static int unionSizeBounded(LongOpenHashSet a, LongOpenHashSet b, int cap) {
        int size = a.size();
        if (size > cap) {
            return size;
        }
        var it = b.iterator();
        while (it.hasNext()) {
            if (!a.contains(it.nextLong())) {
                size++;
                if (size > cap) {
                    return size;
                }
            }
        }
        return size;
    }

    private static boolean isChunkSubset(LongOpenHashSet sub, LongOpenHashSet sup) {
        if (sub.size() > sup.size()) {
            return false;
        }
        var it = sub.iterator();
        while (it.hasNext()) {
            if (!sup.contains(it.nextLong())) {
                return false;
            }
        }
        return true;
    }

    /** Partitions {@code units} into a reusable, largest-first {@link PreparedWave}. */
    public static PreparedWave prepareWave(String worldId, List<WorkUnit> units) {
        if (units == null || units.isEmpty()) {
            return null;
        }
        List<SuperIsland> partitioned = partitionUnits(units);
        int islandCount = partitioned.size();
        SuperIsland[] ordered = partitioned.toArray(new SuperIsland[islandCount]);
        if (islandCount > 1) {
            Arrays.sort(ordered, LARGEST_FIRST);
        }
        boolean allMutexFree = true;
        for (int i = 0; i < islandCount; i++) {
            SuperIsland isl = ordered[i];
            if (isl.islandId() != i) {
                ordered[i] = new SuperIsland(i, isl.units(), isl.processMutexKeys(),
                    isl.footprintChunks(), isl.primaryFootprintKey(),
                    isl.primaryCircuitGroup(), isl.primaryTier());
            }
            if (ordered[i].processMutexKeys().length > 0) {
                allMutexFree = false;
            }
        }
        String resolvedWorld = worldId != null ? worldId : units.get(0).worldId();
        long[] seededCosts = units.get(0).domain() == ModDomain.Kind.ENTITY
            ? seedEntityIslandCosts(resolvedWorld, ordered) : null;
        return new PreparedWave(resolvedWorld, ordered, null, allMutexFree, units.size(), null, seededCosts);
    }

    /** Executes a phase B or phase C compatibility wave on the shared {@link WorkerPool}.
     * Falls back to inline ordered execution when fewer than 2 disjoint super-islands exist or
     * when the shared worker pool is unavailable. */
    public static void runWave(ServerLevel level, ModDomain.Kind domain, List<WorkUnit> units) {
        runWaveOnPool(SharedRuntime.shared().pool(), level, domain, units);
    }

    /** Executes a compatibility wave on the specified {@link WorkerPool}. */
    public static void runWaveOnPool(WorkerPool pool, ServerLevel level,
                                     ModDomain.Kind domain, List<WorkUnit> units) {
        if (units == null || units.isEmpty()) {
            return;
        }
        if (pool == null || !pool.accepting() || pool.count() <= 1 || ModWaveScope.active()) {
            runInlineOrdered(units);
            return;
        }
        boolean hasBounded = false;
        boolean hasLane = false;
        for (int i = 0, n = units.size(); i < n; i++) {
            ModDomain.Tier t = units.get(i).tier();
            if (t == ModDomain.Tier.L1_LANE) {
                hasLane = true;
            } else if (t == ModDomain.Tier.L1_5_TOPOLOGY || t == ModDomain.Tier.L2_REGION) {
                hasBounded = true;
            }
            if (hasBounded && hasLane) {
                break;
            }
        }
        if (hasBounded && hasLane) {
            List<WorkUnit> boundedUnits = new ArrayList<>(units.size());
            List<WorkUnit> laneUnits = new ArrayList<>(units.size() / 2 + 4);
            for (int i = 0, n = units.size(); i < n; i++) {
                WorkUnit u = units.get(i);
                if (u.tier() == ModDomain.Tier.L1_LANE) {
                    laneUnits.add(u);
                } else {
                    boundedUnits.add(u);
                }
            }
            String worldId = level != null ? level.dimension().location().toString() : boundedUnits.get(0).worldId();
            PreparedWave boundedWave = prepareWave(worldId, boundedUnits);
            PreparedWave laneWave = prepareWave(worldId, laneUnits);
            ActiveWave unified = launchUnifiedWavesAsync(pool, level, domain, boundedWave, laneWave, true);
            if (unified != null) {
                unified.awaitAndFinishOnHost();
            } else {
                runPreparedWaveOnPool(pool, level, domain, boundedWave);
                runPreparedWaveOnPool(pool, level, domain, laneWave);
            }
            return;
        }
        runHomogeneousWaveOnPool(pool, level, domain, units);
    }

    private static final int MAX_MUTEX_MERGE_ISLAND_UNITS = 64;

    /** Attaches non-bridging {@code L1_LANE} groups directly onto {@code boundedWave} in O(laneUnits)
     * without re-partitioning the already built bounded islands, appending spanning groups to
     * {@code deferredOut}. */
    public static PreparedWave mergeNonBridgingLaneUnits(PreparedWave boundedWave,
                                                         List<WorkUnit> laneUnits,
                                                         List<WorkUnit> deferredOut) {
        if (boundedWave == null || laneUnits == null || laneUnits.isEmpty()) {
            if (laneUnits != null && deferredOut != null) {
                deferredOut.addAll(laneUnits);
            }
            return boundedWave;
        }
        Map<String, List<WorkUnit>> byLane = new java.util.LinkedHashMap<>();
        for (int i = 0, n = laneUnits.size(); i < n; i++) {
            WorkUnit u = laneUnits.get(i);
            String key = u.processMutexKey() != null && !u.processMutexKey().isEmpty()
                ? u.processMutexKey()
                : (u.topologyKey() != null ? u.topologyKey() : "");
            byLane.computeIfAbsent(key, ignored -> new ArrayList<>(8)).add(u);
        }
        int baseCount = boundedWave.islands.length;
        List<SuperIsland> resultIslands = new ArrayList<>(baseCount + byLane.size());
        for (int i = 0; i < baseCount; i++) {
            resultIslands.add(boundedWave.islands[i]);
        }
        Long2IntOpenHashMap claimedOwner = new Long2IntOpenHashMap(64);
        claimedOwner.defaultReturnValue(-1);
        boolean mergedAny = false;
        int addedUnits = 0;
        boolean allMutexFree = boundedWave.allMutexFree;

        boolean hasAdaptiveWorld = boundedWave.worldId != null && AdaptiveFootprintRegistry.hasWorld(boundedWave.worldId);
        LongOpenHashSet adaptiveScratch = hasAdaptiveWorld ? new LongOpenHashSet(8) : null;

        for (List<WorkUnit> group : byLane.values()) {
            int owner = -1;
            boolean bridges = false;
            LongOpenHashSet groupChunks = new LongOpenHashSet(Math.max(4, group.size()));
            for (int i = 0, gn = group.size(); i < gn && !bridges; i++) {
                WorkUnit u = group.get(i);
                long[] seeds = u.initialChunks();
                if (seeds != null) {
                    int radius = Math.max(0, Math.min(2, u.haloRadius()));
                    for (long ck : seeds) {
                        if (radius == 0) {
                            groupChunks.add(ck);
                            int hit = mergedChunkOwner(boundedWave, claimedOwner, ck);
                            if (hit == ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                                bridges = true;
                                break;
                            }
                            if (hit >= 0) {
                                if (owner < 0) {
                                    owner = hit;
                                } else if (owner != hit) {
                                    bridges = true;
                                    break;
                                }
                            }
                        } else {
                            int cx = ChunkPos.getX(ck);
                            int cz = ChunkPos.getZ(ck);
                            for (int dx = -radius; dx <= radius && !bridges; dx++) {
                                for (int dz = -radius; dz <= radius; dz++) {
                                    long expanded = ChunkPos.asLong(cx + dx, cz + dz);
                                    groupChunks.add(expanded);
                                    int hit = mergedChunkOwner(boundedWave, claimedOwner, expanded);
                                    if (hit == ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                                        bridges = true;
                                        break;
                                    }
                                    if (hit >= 0) {
                                        if (owner < 0) {
                                            owner = hit;
                                        } else if (owner != hit) {
                                            bridges = true;
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!bridges && hasAdaptiveWorld) {
                    String aKey = u.adaptiveKey();
                    if (!aKey.isEmpty() && !aKey.equals(u.circuitGroup())) {
                        adaptiveScratch.clear();
                        AdaptiveFootprintRegistry.copyInto(boundedWave.worldId, aKey, adaptiveScratch);
                        if (!adaptiveScratch.isEmpty()) {
                            var it = adaptiveScratch.iterator();
                            while (it.hasNext()) {
                                long ck = it.nextLong();
                                groupChunks.add(ck);
                                int hit = mergedChunkOwner(boundedWave, claimedOwner, ck);
                                if (hit == ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                                    bridges = true;
                                    break;
                                }
                                if (hit >= 0) {
                                    if (owner < 0) {
                                        owner = hit;
                                    } else if (owner != hit) {
                                        bridges = true;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (bridges) {
                if (deferredOut != null) {
                    deferredOut.addAll(group);
                }
                continue;
            }
            if (owner >= 0) {
                SuperIsland existing = resultIslands.get(owner);
                if (existing.units().size() >= MAX_MUTEX_MERGE_ISLAND_UNITS
                    && existing.processMutexKeys().length == 0
                    && hasProcessMutexKey(group)) {
                    if (deferredOut != null) {
                        deferredOut.addAll(group);
                    }
                    continue;
                }
            }
            mergedAny = true;
            addedUnits += group.size();
            int targetIdx;
            if (owner >= 0) {
                targetIdx = owner;
                SuperIsland existing = resultIslands.get(owner);
                List<WorkUnit> combined = new ArrayList<>(existing.units().size() + group.size());
                combined.addAll(existing.units());
                combined.addAll(group);
                Set<String> mutexSet = new LinkedHashSet<>();
                for (String mk : existing.processMutexKeys()) {
                    mutexSet.add(mk);
                }
                for (int i = 0, gn = group.size(); i < gn; i++) {
                    String mk = group.get(i).processMutexKey();
                    if (mk != null && !mk.isEmpty()) {
                        mutexSet.add(mk);
                    }
                }
                String[] mutexArr = mutexSet.isEmpty() ? new String[0] : mutexSet.toArray(new String[0]);
                if (mutexArr.length > 0) {
                    allMutexFree = false;
                }
                LongOpenHashSet combinedChunks = new LongOpenHashSet(
                    existing.footprintChunks().size() + groupChunks.size());
                combinedChunks.addAll(existing.footprintChunks());
                combinedChunks.addAll(groupChunks);
                resultIslands.set(owner, new SuperIsland(owner, combined, mutexArr, combinedChunks,
                    existing.primaryFootprintKey(), existing.primaryCircuitGroup(), existing.primaryTier()));
            } else {
                targetIdx = resultIslands.size();
                Set<String> mutexSet = new LinkedHashSet<>(2);
                String primaryKey = "";
                String primaryGroup = "";
                for (int i = 0, gn = group.size(); i < gn; i++) {
                    WorkUnit u = group.get(i);
                    if (primaryKey.isEmpty() && u.topologyKey() != null && !u.topologyKey().isEmpty()) {
                        primaryKey = u.topologyKey();
                    }
                    if (primaryGroup.isEmpty() && u.circuitGroup() != null && !u.circuitGroup().isEmpty()) {
                        primaryGroup = u.circuitGroup();
                    }
                    String mk = u.processMutexKey();
                    if (mk != null && !mk.isEmpty()) {
                        mutexSet.add(mk);
                    }
                }
                String[] mutexArr = mutexSet.isEmpty() ? new String[0] : mutexSet.toArray(new String[0]);
                if (mutexArr.length > 0) {
                    allMutexFree = false;
                }
                resultIslands.add(new SuperIsland(targetIdx, group, mutexArr, groupChunks,
                    primaryKey, primaryGroup, ModDomain.Tier.L1_LANE));
            }
            var it = groupChunks.iterator();
            while (it.hasNext()) {
                claimedOwner.put(it.nextLong(), targetIdx);
            }
        }
        if (!mergedAny) {
            return boundedWave;
        }
        SuperIsland[] arr = resultIslands.toArray(new SuperIsland[0]);
        if (arr.length > 1) {
            Arrays.sort(arr, LARGEST_FIRST);
        }
        for (int i = 0; i < arr.length; i++) {
            SuperIsland isl = arr[i];
            if (isl.islandId() != i) {
                arr[i] = new SuperIsland(i, isl.units(), isl.processMutexKeys(),
                    isl.footprintChunks(), isl.primaryFootprintKey(),
                    isl.primaryCircuitGroup(), isl.primaryTier());
            }
        }
        return new PreparedWave(boundedWave.worldId, arr, null, allMutexFree,
            boundedWave.totalUnits + addedUnits);
    }

    private static boolean hasProcessMutexKey(List<WorkUnit> group) {
        for (int i = 0, n = group.size(); i < n; i++) {
            String mk = group.get(i).processMutexKey();
            if (mk != null && !mk.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static int mergedChunkOwner(PreparedWave boundedWave, Long2IntOpenHashMap claimedOwner, long ck) {
        int b = boundedWave.ownerIslandOf(ck);
        if (b != -1) {
            return b;
        }
        return claimedOwner.get(ck);
    }

    /** Splits {@code laneUnits} into groups that can merge into {@code boundedWave} without bridging
     * two distinct bounded islands (returned) vs. groups that span 2+ bounded islands (appended to
     * {@code deferredOut}). */
    public static List<WorkUnit> extractNonBridgingLaneUnits(PreparedWave boundedWave,
                                                             List<WorkUnit> laneUnits,
                                                             List<WorkUnit> deferredOut) {
        if (boundedWave == null || laneUnits == null || laneUnits.isEmpty()) {
            if (laneUnits != null && deferredOut != null) {
                deferredOut.addAll(laneUnits);
            }
            return List.of();
        }
        Map<String, List<WorkUnit>> byLane = new java.util.LinkedHashMap<>();
        for (int i = 0, n = laneUnits.size(); i < n; i++) {
            WorkUnit u = laneUnits.get(i);
            String key = u.processMutexKey() != null && !u.processMutexKey().isEmpty()
                ? u.processMutexKey()
                : (u.topologyKey() != null ? u.topologyKey() : "");
            byLane.computeIfAbsent(key, ignored -> new ArrayList<>(8)).add(u);
        }
        List<WorkUnit> mergeable = new ArrayList<>(laneUnits.size());
        Long2IntOpenHashMap claimedTag = new Long2IntOpenHashMap(64);
        claimedTag.defaultReturnValue(Integer.MIN_VALUE);
        int groupSeq = 0;
        for (List<WorkUnit> group : byLane.values()) {
            groupSeq++;
            int owner = -1;
            boolean bridges = false;
            for (int i = 0, gn = group.size(); i < gn && !bridges; i++) {
                WorkUnit u = group.get(i);
                long[] seeds = u.initialChunks();
                if (seeds == null) {
                    continue;
                }
                int radius = Math.max(0, Math.min(2, u.haloRadius()));
                for (long ck : seeds) {
                    if (radius == 0) {
                        int hit = effectiveChunkOwner(boundedWave, claimedTag, ck);
                        if (hit == ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                            bridges = true;
                            break;
                        }
                        if (hit >= 0) {
                            if (owner < 0) {
                                owner = hit;
                            } else if (owner != hit) {
                                bridges = true;
                                break;
                            }
                        }
                    } else {
                        int cx = ChunkPos.getX(ck);
                        int cz = ChunkPos.getZ(ck);
                        for (int dx = -radius; dx <= radius && !bridges; dx++) {
                            for (int dz = -radius; dz <= radius; dz++) {
                                int hit = effectiveChunkOwner(boundedWave, claimedTag,
                                    ChunkPos.asLong(cx + dx, cz + dz));
                                if (hit == ModWaveScope.WaveClaimBoard.MULTI_OWNER) {
                                    bridges = true;
                                    break;
                                }
                                if (hit >= 0) {
                                    if (owner < 0) {
                                        owner = hit;
                                    } else if (owner != hit) {
                                        bridges = true;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (bridges) {
                if (deferredOut != null) {
                    deferredOut.addAll(group);
                }
            } else {
                mergeable.addAll(group);
                int tag = owner >= 0 ? owner : (-1000 - groupSeq);
                for (int i = 0, gn = group.size(); i < gn; i++) {
                    WorkUnit u = group.get(i);
                    long[] seeds = u.initialChunks();
                    if (seeds == null) {
                        continue;
                    }
                    int radius = Math.max(0, Math.min(2, u.haloRadius()));
                    for (long ck : seeds) {
                        if (radius == 0) {
                            claimedTag.put(ck, tag);
                        } else {
                            int cx = ChunkPos.getX(ck);
                            int cz = ChunkPos.getZ(ck);
                            for (int dx = -radius; dx <= radius; dx++) {
                                for (int dz = -radius; dz <= radius; dz++) {
                                    claimedTag.put(ChunkPos.asLong(cx + dx, cz + dz), tag);
                                }
                            }
                        }
                    }
                }
            }
        }
        return mergeable;
    }

    private static int effectiveChunkOwner(PreparedWave boundedWave, Long2IntOpenHashMap claimedTag, long ck) {
        int b = boundedWave.ownerIslandOf(ck);
        if (b != -1) {
            return b;
        }
        int prev = claimedTag.get(ck);
        return prev >= 0 ? prev : -1;
    }

    /** Executes a pre-partitioned {@link PreparedWave} on the shared {@link WorkerPool}. */
    public static void runPreparedWave(ServerLevel level, ModDomain.Kind domain, PreparedWave prepared) {
        runPreparedWaveOnPool(SharedRuntime.shared().pool(), level, domain, prepared, null);
    }

    /** Executes a pre-partitioned {@link PreparedWave} on the shared {@link WorkerPool}, running
     * optional spatially disjoint host work on the calling thread while workers execute the wave. */
    public static void runPreparedWave(ServerLevel level, ModDomain.Kind domain,
                                       PreparedWave prepared, Runnable hostOverlapWork) {
        runPreparedWaveOnPool(SharedRuntime.shared().pool(), level, domain, prepared, hostOverlapWork);
    }

    /** Executes a pre-partitioned {@link PreparedWave} on {@code pool}, using lock-free LPT
     * work-stealing when all islands are mutex-free and {@link ModLaneCoordinator} otherwise. */
    public static void runPreparedWaveOnPool(WorkerPool pool, ServerLevel level,
                                             ModDomain.Kind domain, PreparedWave prepared) {
        runPreparedWaveOnPool(pool, level, domain, prepared, null);
    }

    private static int budgetDomainOf(ModDomain.Kind domain) {
        if (domain == ModDomain.Kind.BLOCK_ENTITY) {
            return RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY;
        }
        if (domain == ModDomain.Kind.ENTITY) {
            return RegionBudgetScheduler.DOMAIN_ENTITY;
        }
        return -1;
    }

    private static void updateMaxLong(AtomicLong target, long candidate) {
        long prev;
        while (candidate > (prev = target.get())) {
            if (target.compareAndSet(prev, candidate)) {
                return;
            }
        }
    }

    private static void recordExecutedIslandForBudget(String worldId, int budgetDomain, long budgetTickSeq,
                                                      SuperIsland isl, long elapsedNanos,
                                                      AtomicLong executedCpuSum, AtomicLong maxExecutedIsland,
                                                      AtomicInteger executedIslandCount) {
        if (budgetDomain < 0 || elapsedNanos <= 0L || !RegionBudgetScheduler.enabled()) {
            return;
        }
        RegionBudgetScheduler.recordIslandActual(worldId, budgetDomain, budgetTickSeq,
            isl.anchorChunk(), isl.budgetFingerprint(), isl.budgetLabel(), elapsedNanos);
        if (executedCpuSum != null) {
            executedCpuSum.addAndGet(elapsedNanos);
        }
        if (maxExecutedIsland != null) {
            updateMaxLong(maxExecutedIsland, elapsedNanos);
        }
        if (executedIslandCount != null) {
            executedIslandCount.incrementAndGet();
        }
    }

    /** Live asynchronous wave handle enabling overlapping waves, host tail-stealing, and region DAGs. */
    public static final class ActiveWave {
        private final ServerLevel level;
        private final String worldId;
        private final ModDomain.Kind domain;
        private final int budgetDomain;
        private final long budgetTickSeq;
        private final int effectiveWorkers;
        private final PreparedWave prepared;
        private final SuperIsland[] islands;
        private final FreeIslands free;
        private final ModWaveScope[] scopes;
        private final FlatDagScheduler.Execution flatExecution;
        private final ModWaveScope[][] chunkChildScopes;
        private final AtomicLong[] islandCostAccum;
        private final AtomicBoolean[] islandReclaimed;
        private final AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes;
        private final AtomicBoolean anyNonEmptyBoundedScope;
        private final AtomicBoolean workerBoundedRefreshed;
        private final AtomicBoolean workerLaneRefreshed;
        private final long waveLaunchNanos;
        private final AtomicLong executedCpuSumNanos;
        private final AtomicLong maxExecutedIslandNanos;
        private final AtomicInteger executedIslandCount;
        private final PreparedWave lanePrepared;
        private final ModWaveScope[] laneScopes;
        private final ModLaneCoordinator.DeferredQueue laneRejected;
        private final boolean deferEntered;
        private boolean finished;

        ActiveWave(ServerLevel level, String worldId, ModDomain.Kind domain,
                   int budgetDomain, long budgetTickSeq, int effectiveWorkers,
                   PreparedWave prepared,
                   SuperIsland[] islands, FreeIslands free, ModWaveScope[] scopes,
                   FlatDagScheduler.Execution flatExecution, ModWaveScope[][] chunkChildScopes,
                   AtomicLong[] islandCostAccum, AtomicBoolean[] islandReclaimed,
                   AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes,
                   AtomicBoolean anyNonEmptyBoundedScope,
                   AtomicBoolean workerBoundedRefreshed, AtomicBoolean workerLaneRefreshed,
                   long waveLaunchNanos, AtomicLong executedCpuSumNanos,
                   AtomicLong maxExecutedIslandNanos, AtomicInteger executedIslandCount,
                   PreparedWave lanePrepared, ModWaveScope[] laneScopes,
                   ModLaneCoordinator.DeferredQueue laneRejected,
                   boolean deferEntered) {
            this.level = level;
            this.worldId = worldId;
            this.domain = domain;
            this.budgetDomain = budgetDomain;
            this.budgetTickSeq = budgetTickSeq;
            this.effectiveWorkers = Math.max(1, effectiveWorkers);
            this.prepared = prepared;
            this.islands = islands;
            this.free = free;
            this.scopes = scopes;
            this.flatExecution = flatExecution;
            this.chunkChildScopes = chunkChildScopes;
            this.islandCostAccum = islandCostAccum;
            this.islandReclaimed = islandReclaimed;
            this.nonEmptyBoundedScopes = nonEmptyBoundedScopes;
            this.anyNonEmptyBoundedScope = anyNonEmptyBoundedScope;
            this.workerBoundedRefreshed = workerBoundedRefreshed;
            this.workerLaneRefreshed = workerLaneRefreshed;
            this.waveLaunchNanos = waveLaunchNanos;
            this.executedCpuSumNanos = executedCpuSumNanos;
            this.maxExecutedIslandNanos = maxExecutedIslandNanos;
            this.executedIslandCount = executedIslandCount;
            this.lanePrepared = lanePrepared;
            this.laneScopes = laneScopes;
            this.laneRejected = laneRejected;
            this.deferEntered = deferEntered;
        }

        public boolean workerOrderRefreshed() {
            return workerBoundedRefreshed != null && workerBoundedRefreshed.get();
        }

        public boolean isDone() {
            return flatExecution != null ? flatExecution.isDone() : free.done.isDone();
        }

        /**
         * Returns an independent notification of node completion.
         *
         * <p>Host-side scope flushing still requires {@link #awaitAndFinishOnHost()}.
         */
        public CompletableFuture<Void> future() {
            return flatExecution != null ? flatExecution.future() : free.done.copy();
        }

        private boolean tryDrainOneDeferredLane() {
            return laneRejected != null && laneRejected.tryRunOne();
        }

        /** Steals at most one ready node or lightest mutex-free island on the calling host thread. */
        public boolean tryStealTailOnHost() {
            if (flatExecution != null) {
                return flatExecution.tryStealOne() || tryDrainOneDeferredLane();
            }
            if (free.done.isDone()) {
                return false;
            }
            int slot = claimTail(free.deque);
            if (slot >= 0) {
                free.execute(slot, false);
                return true;
            }
            return prepared.tryStealChunkDagShard();
        }

        /** Awaits all nodes, including deferred lanes, before flushing scopes on the host. */
        public void awaitAndFinishOnHost() {
            awaitAndFinishOnHost(null);
        }

        private void reportDequeuedWaveWallClock() {
            if (budgetDomain < 0 || waveLaunchNanos <= 0L
                    || executedIslandCount == null || executedIslandCount.get() <= 0) {
                return;
            }
            long rawElapsed = System.nanoTime() - waveLaunchNanos;
            long cpuSum = executedCpuSumNanos != null ? executedCpuSumNanos.get() : 0L;
            long maxIsl = maxExecutedIslandNanos != null ? maxExecutedIslandNanos.get() : 0L;
            long workBound = Math.max(maxIsl, cpuSum / effectiveWorkers);
            long effWall = workBound > 0L ? Math.min(rawElapsed, workBound) : rawElapsed;
            if (effWall > 0L) {
                RegionBudgetScheduler.recordWaveWallClock(worldId, budgetDomain, effWall);
            }
        }

        /** Awaits completion cooperatively, falling back to {@code secondaryStealer} on tail stragglers
         * so the host thread advances independent pre-launched DAG work instead of parking. */
        public void awaitAndFinishOnHost(java.util.function.BooleanSupplier secondaryStealer) {
            if (finished) {
                return;
            }
            finished = true;
            try {
                if (flatExecution != null) {
                    java.util.function.BooleanSupplier awaitStealer = laneRejected == null
                        ? secondaryStealer
                        : () -> tryDrainOneDeferredLane()
                            || (secondaryStealer != null && secondaryStealer.getAsBoolean());
                    flatExecution.await(false, true, awaitStealer);
                    reportDequeuedWaveWallClock();
                    if (islandCostAccum != null) {
                        for (int i = 0; i < islandCostAccum.length; i++) {
                            if (islandReclaimed != null && islandReclaimed[i].get()) {
                                continue;
                            }
                            AtomicLong acc = islandCostAccum[i];
                            if (acc != null) {
                                long elapsed = acc.get();
                                if (elapsed > 0L) {
                                    prepared.recordIslandCost(i, elapsed);
                                }
                            }
                        }
                    }
                    if (chunkChildScopes != null) {
                        for (int i = 0; i < chunkChildScopes.length; i++) {
                            if (islandReclaimed != null && islandReclaimed[i].get()) {
                                continue;
                            }
                            ModWaveScope[] children = chunkChildScopes[i];
                            if (children != null) {
                                ModWaveScope parent = scopes[i];
                                for (int s = 0; s < children.length; s++) {
                                    parent.mergeSubShard(children[s]);
                                }
                            }
                        }
                    }
                } else {
                    if (free.done.isDone()) {
                        free.done.join();
                    } else {
                        java.util.function.BooleanSupplier stealer = secondaryStealer == null
                            ? this::tryStealTailOnHost
                            : () -> tryStealTailOnHost() || secondaryStealer.getAsBoolean();
                        CooperativeWait.awaitFuture(free.done, true, false, stealer);
                    }
                    reportDequeuedWaveWallClock();
                }
                if (lanePrepared != null && (workerLaneRefreshed == null || !workerLaneRefreshed.get())
                        && (laneRejected == null || laneRejected.isEmpty())) {
                    lanePrepared.refreshOrderAndSnapshot(worldId, domain);
                }
                if (prepared != null && (workerBoundedRefreshed == null || !workerBoundedRefreshed.get())) {
                    prepared.refreshOrderAndSnapshot(worldId, domain);
                }
                int islandCount = islands.length;
                if (nonEmptyBoundedScopes != null) {
                    if (islandReclaimed != null) {
                        for (int i = 0; i < islandCount; i++) {
                            if (islandReclaimed[i].compareAndSet(false, true)
                                    && scopes[i].hasPendingHostFlush()) {
                                nonEmptyBoundedScopes.set(i, scopes[i]);
                                anyNonEmptyBoundedScope.set(true);
                            }
                        }
                    }
                    boolean hasBounded = anyNonEmptyBoundedScope != null && anyNonEmptyBoundedScope.get();
                    int nonEmptyBounded = 0;
                    int comparatorIslands = 0;
                    if (hasBounded) {
                        for (int i = 0; i < islandCount; i++) {
                            ModWaveScope s = nonEmptyBoundedScopes.get(i);
                            if (s != null) {
                                nonEmptyBounded++;
                                if (s.hasDeferredComparators()) {
                                    comparatorIslands++;
                                }
                            }
                        }
                    }
                    RegionBudgetScheduler.recordWorkerReclaimScopes(islandCount - nonEmptyBounded, islandCount);
                    boolean hasLane = false;
                    if (laneScopes != null) {
                        for (int i = 0; i < laneScopes.length; i++) {
                            if (laneScopes[i].hasPendingHostFlush()) {
                                hasLane = true;
                                if (laneScopes[i].hasDeferredComparators()) {
                                    comparatorIslands++;
                                }
                            }
                        }
                    }
                    if (hasBounded || hasLane) {
                        LongOpenHashSet waveComparatorDedupe = comparatorIslands > 1
                            ? new LongOpenHashSet(16) : null;
                        if (hasBounded) {
                            for (int i = 0; i < islandCount; i++) {
                                ModWaveScope s = nonEmptyBoundedScopes.get(i);
                                if (s != null) {
                                    s.flushOnHost(waveComparatorDedupe);
                                }
                            }
                        }
                        if (hasLane) {
                            for (int i = 0; i < laneScopes.length; i++) {
                                if (laneScopes[i].hasPendingHostFlush()) {
                                    laneScopes[i].flushOnHost(waveComparatorDedupe);
                                }
                            }
                        }
                    }
                } else {
                    int comparatorIslands = 0;
                    for (int i = 0; i < islandCount; i++) {
                        if (scopes[i].hasDeferredComparators()) {
                            comparatorIslands++;
                        }
                    }
                    if (laneScopes != null) {
                        for (int i = 0; i < laneScopes.length; i++) {
                            if (laneScopes[i].hasDeferredComparators()) {
                                comparatorIslands++;
                            }
                        }
                    }
                    LongOpenHashSet waveComparatorDedupe = comparatorIslands > 1 ? new LongOpenHashSet(16) : null;
                    for (int i = 0; i < islandCount; i++) {
                        scopes[i].flushOnHost(waveComparatorDedupe);
                    }
                    if (laneScopes != null) {
                        for (int i = 0; i < laneScopes.length; i++) {
                            laneScopes[i].flushOnHost(waveComparatorDedupe);
                        }
                    }
                }
            } finally {
                if (deferEntered) {
                    CooperativeWait.exitWaveDeferral();
                }
            }
        }
    }

    // Every claimed island owns its slot through accounting and reclamation. Dropping a queued
    // helper may close the remaining interval, but cannot complete a wave ahead of active writers.
    private static final class FreeIslands implements WorkerPool.DropAware {
        final AtomicLong deque;
        final CompletableFuture<Void> done = new CompletableFuture<>();
        private final AtomicInteger remaining;
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        private final IntConsumer body;
        private final Runnable refresh;

        FreeIslands(int count, IntConsumer body, Runnable refresh) {
            this.deque = new AtomicLong(count);
            this.remaining = new AtomicInteger(count);
            this.body = body;
            this.refresh = refresh;
            if (count == 0) {
                done.complete(null);
            }
        }

        @Override
        public void run() {
            int slot;
            while ((slot = claimHead(deque)) >= 0) {
                execute(slot, true);
            }
        }

        void execute(int slot, boolean worker) {
            try {
                body.accept(slot);
            } catch (Throwable fault) {
                failure.compareAndSet(null, fault);
                dropped();
            } finally {
                finish(1, worker);
            }
        }

        @Override
        public void dropped() {
            long prior = deque.getAndSet(0L);
            int skipped = (int) prior - (int) (prior >>> 32);
            if (skipped > 0) {
                failure.compareAndSet(null, new CancellationException("worker pool shut down"));
                finish(skipped, false);
            }
        }

        private void finish(int count, boolean worker) {
            if (remaining.addAndGet(-count) != 0) {
                return;
            }
            Throwable fault = failure.get();
            if (worker && fault == null) {
                try {
                    refresh.run();
                } catch (Throwable error) {
                    fault = error;
                }
            }
            if (fault == null) {
                done.complete(null);
            } else {
                done.completeExceptionally(fault);
            }
        }
    }

    private static int claimHead(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            long next = (((long) (head + 1)) << 32) | (tail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return head;
            }
        }
    }

    private static int claimTail(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            // Keep slot 0 (heaviest LPT island) for workers when more than one island remains so
            // the host stays responsive to cooperative pumps.
            int nextTail = tail - 1;
            if (nextTail == 0 && head == 0 && tail > 1) {
                return -1;
            }
            long next = (((long) head) << 32) | (nextTail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return nextTail;
            }
        }
    }

    /** Executes a pre-partitioned {@link PreparedWave} with host overlap work and optional active mask. */
    public static void runPreparedWave(ServerLevel level, ModDomain.Kind domain,
                                       PreparedWave prepared, Runnable hostOverlapWork,
                                       boolean[] activeMask, long budgetTickSeq) {
        runPreparedWaveOnPool(SharedRuntime.shared().pool(), level, domain, prepared,
            hostOverlapWork, activeMask, budgetTickSeq);
    }

    /** Launches a pre-partitioned {@link PreparedWave} asynchronously on {@code pool}, returning a
     * handle for concurrent overlap and host tail-stealing, or {@code null} when inline fallback is required. */
    public static ActiveWave launchPreparedWaveAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain, PreparedWave prepared,
                                                     boolean manageDeferral) {
        return launchPreparedWaveAsync(pool, level, domain, prepared, manageDeferral, null, 0L);
    }

    /** Launches a pre-partitioned {@link PreparedWave} asynchronously with optional safe-point island mask. */
    public static ActiveWave launchPreparedWaveAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain, PreparedWave prepared,
                                                     boolean manageDeferral,
                                                     boolean[] activeMask, long budgetTickSeq) {
        if (prepared == null || prepared.islands.length == 0 || pool == null || !pool.accepting()
            || pool.count() < 1 || ModWaveScope.active()) {
            return null;
        }
        SuperIsland[] islands = prepared.islands;
        int islandCount = islands.length;
        String worldId = level != null ? level.dimension().location().toString() : prepared.worldId;
        long gameTime = level != null ? level.getGameTime() : 0L;
        int[] order = prepared.dispatchOrder();

        ModWaveScope.WaveClaimBoard claimBoard = new ModWaveScope.WaveClaimBoard(worldId, prepared.declaredOwner);
        ModWaveScope[] scopes = new ModWaveScope[islandCount];
        for (int i = 0; i < islandCount; i++) {
            SuperIsland island = islands[i];
            scopes[i] = new ModWaveScope(level, worldId, i, island.adaptiveFootprintKey(),
                island.primaryCircuitGroup(), domain, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }

        int admittedIslands = 0;
        if (activeMask == null) {
            admittedIslands = islandCount;
        } else {
            for (int i = 0; i < islandCount; i++) {
                if (activeMask[i]) {
                    admittedIslands++;
                }
            }
        }
        WAVES_EXECUTED.incrementAndGet();
        ISLANDS_EXECUTED.addAndGet(admittedIslands);
        boolean deferEntered = manageDeferral && CooperativeWait.enterWaveDeferral();
        FreeIslands free = null;
        FlatDagScheduler.Execution flatExecution = null;
        ModWaveScope[][] chunkChildScopes = null;
        AtomicLong[] islandCostAccum = null;
        AtomicBoolean[] islandReclaimed = null;
        AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes = null;
        AtomicBoolean anyNonEmptyBoundedScope = null;
        AtomicBoolean workerBoundedRefreshed = null;
        final int budgetDomain = budgetDomainOf(domain);
        final int effectiveWorkers = Math.max(1, pool.count());
        long launchNanos = budgetDomain >= 0 ? System.nanoTime() : 0L;
        final AtomicLong executedCpuSum = budgetDomain >= 0 ? new AtomicLong() : null;
        final AtomicLong maxExecutedIsland = budgetDomain >= 0 ? new AtomicLong() : null;
        final AtomicInteger executedIslandCount = budgetDomain >= 0 ? new AtomicInteger() : null;
        try {
            if (prepared.allMutexFree && (prepared.hasAnyChunkDagPlan() || prepared.hasIslandConflictGraph())) {
                int totalNodes = 0;
                int estEdges = prepared.hasIslandConflictGraph() ? prepared.islandConflictGraph().edgeCount() : 0;
                for (int slot = 0; slot < islandCount; slot++) {
                    int idx = order[slot];
                    ChunkDagPlan plan = prepared.chunkDagPlan(idx);
                    if (plan != null) {
                        int k = plan.chunkShards.length;
                        totalNodes += k + (plan.tailUnits != null && plan.tailUnits.length > 0 ? 1 : 0);
                        estEdges += plan.graph.edgeCount() + k;
                    } else {
                        totalNodes += 1;
                    }
                }
                int[] nodeIsland = new int[totalNodes];
                int[] nodeShard = new int[totalNodes];
                int[] islandNodeBase = new int[islandCount];
                int[] islandTailNode = new int[islandCount];
                AtomicInteger[] islandRemainingNodes = new AtomicInteger[islandCount];
                islandReclaimed = new AtomicBoolean[islandCount];
                nonEmptyBoundedScopes = new AtomicReferenceArray<>(islandCount);
                anyNonEmptyBoundedScope = new AtomicBoolean();
                workerBoundedRefreshed = new AtomicBoolean();
                Arrays.fill(islandTailNode, -1);
                it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom =
                    new it.unimi.dsi.fastutil.ints.IntArrayList(Math.max(16, estEdges));
                it.unimi.dsi.fastutil.ints.IntArrayList edgeTo =
                    new it.unimi.dsi.fastutil.ints.IntArrayList(Math.max(16, estEdges));
                chunkChildScopes = prepared.hasAnyChunkDagPlan() ? new ModWaveScope[islandCount][] : null;
                islandCostAccum = prepared.hasAnyChunkDagPlan() ? new AtomicLong[islandCount] : null;
                int cursor = 0;
                for (int slot = 0; slot < islandCount; slot++) {
                    int idx = order[slot];
                    islandNodeBase[idx] = cursor;
                    islandReclaimed[idx] = new AtomicBoolean();
                    ChunkDagPlan plan = prepared.chunkDagPlan(idx);
                    if (plan == null) {
                        islandRemainingNodes[idx] = new AtomicInteger(1);
                        nodeIsland[cursor] = idx;
                        nodeShard[cursor] = -1;
                        cursor++;
                        continue;
                    }
                    int k = plan.chunkShards.length;
                    boolean hasTail = plan.tailUnits != null && plan.tailUnits.length > 0;
                    islandRemainingNodes[idx] = new AtomicInteger(k + (hasTail ? 1 : 0));
                    int base = cursor;
                    ModWaveScope[] children = new ModWaveScope[k];
                    for (int s = 0; s < k; s++) {
                        children[s] = plan.forkScope(scopes[idx], s);
                        nodeIsland[cursor] = idx;
                        nodeShard[cursor] = s;
                        cursor++;
                    }
                    chunkChildScopes[idx] = children;
                    islandCostAccum[idx] = new AtomicLong();
                    int tailNode = -1;
                    if (hasTail) {
                        tailNode = cursor;
                        islandTailNode[idx] = tailNode;
                        nodeIsland[cursor] = idx;
                        nodeShard[cursor] = -2;
                        cursor++;
                    }
                    FlatDagScheduler.Graph sub = plan.graph;
                    for (int u = 0; u < k; u++) {
                        int eStart = sub.edgeStart(u);
                        int eEnd = sub.edgeEnd(u);
                        if (eStart == eEnd) {
                            if (tailNode >= 0) {
                                edgeFrom.add(base + u);
                                edgeTo.add(tailNode);
                            }
                        } else {
                            for (int e = eStart; e < eEnd; e++) {
                                edgeFrom.add(base + u);
                                edgeTo.add(base + sub.edgeTarget(e));
                            }
                        }
                    }
                }
                int joins = appendIslandConflictEdges(prepared, islandNodeBase, islandTailNode,
                    edgeFrom, edgeTo, cursor);
                FlatDagScheduler.Graph flatGraph = FlatDagScheduler.Graph.buildWithBarriers(
                    cursor + joins, edgeFrom.elements(), edgeTo.elements(), edgeFrom.size(), null, cursor, joins);
                final ModWaveScope[][] childScopesRef = chunkChildScopes;
                final AtomicLong[] costAccumRef = islandCostAccum;
                final AtomicBoolean[] reclaimedRef = islandReclaimed;
                final AtomicReferenceArray<ModWaveScope> nonEmptyRef = nonEmptyBoundedScopes;
                final AtomicBoolean anyNonEmptyRef = anyNonEmptyBoundedScope;
                final AtomicBoolean refreshedRef = workerBoundedRefreshed;
                flatExecution = FlatDagScheduler.launchAsync(pool, flatGraph, nodeId -> {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            reclaimedRef[idx].set(true);
                        }
                        return;
                    }
                    int shard = nodeShard[nodeId];
                    long t0 = System.nanoTime();
                    try {
                        if (shard == -1) {
                            executeIslandOnWorker(worldId, islands[idx], scopes[idx]);
                        } else if (shard >= 0) {
                            executeChunkDagShardOnCurrentThread(worldId, prepared, idx, shard,
                                childScopesRef[idx][shard]);
                        } else {
                            executeChunkDagTailOnCurrentThread(worldId, prepared, idx, scopes[idx]);
                        }
                    } finally {
                        long elapsed = System.nanoTime() - t0;
                        if (shard >= 0) {
                            prepared.recordShardCostExternal(idx, shard, elapsed);
                        }
                        AtomicLong acc = costAccumRef != null ? costAccumRef[idx] : null;
                        if (acc != null) {
                            acc.addAndGet(elapsed);
                        } else {
                            prepared.recordIslandCost(idx, elapsed);
                        }
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            long islandTotal = acc != null ? acc.get() : elapsed;
                            if (acc != null && islandTotal > 0L) {
                                prepared.recordIslandCost(idx, islandTotal);
                            }
                            recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, islands[idx],
                                islandTotal, executedCpuSum, maxExecutedIsland, executedIslandCount);
                            if (reclaimedRef[idx].compareAndSet(false, true)) {
                                if (childScopesRef != null && childScopesRef[idx] != null) {
                                    ModWaveScope[] children = childScopesRef[idx];
                                    ModWaveScope parent = scopes[idx];
                                    for (int s = 0; s < children.length; s++) {
                                        parent.mergeSubShard(children[s]);
                                    }
                                }
                                if (scopes[idx].hasPendingHostFlush()) {
                                    nonEmptyRef.set(idx, scopes[idx]);
                                    anyNonEmptyRef.set(true);
                                }
                            }
                        }
                    }
                }, null, Math.min(cursor, pool.count()), null, () -> {
                    prepared.refreshOrderAndSnapshot(worldId, domain);
                    refreshedRef.set(true);
                });
            } else if (prepared.allMutexFree) {
                // The worker head and host tail must consume the same admitted island set.
                final int[] admittedOrder;
                if (admittedIslands == islandCount) {
                    admittedOrder = order;
                } else {
                    admittedOrder = new int[admittedIslands];
                    int next = 0;
                    for (int idx : order) {
                        if (activeMask[idx]) {
                            admittedOrder[next++] = idx;
                        }
                    }
                }
                islandReclaimed = new AtomicBoolean[islandCount];
                for (int i = 0; i < islandCount; i++) {
                    islandReclaimed[i] = new AtomicBoolean();
                }
                nonEmptyBoundedScopes = new AtomicReferenceArray<>(islandCount);
                anyNonEmptyBoundedScope = new AtomicBoolean();
                workerBoundedRefreshed = new AtomicBoolean();
                final AtomicBoolean[] reclaimedRef = islandReclaimed;
                final AtomicReferenceArray<ModWaveScope> nonEmptyRef = nonEmptyBoundedScopes;
                final AtomicBoolean anyNonEmptyRef = anyNonEmptyBoundedScope;
                final AtomicBoolean refreshedRef = workerBoundedRefreshed;
                int workerCount = Math.min(admittedIslands, pool.count());
                free = new FreeIslands(admittedIslands, slot -> {
                    int idx = admittedOrder[slot];
                    long t0 = System.nanoTime();
                    try {
                        executeIslandOnWorker(worldId, islands[idx], scopes[idx],
                            prepared.chunkDagPlan(idx), prepared, idx);
                    } finally {
                        long elapsed = System.nanoTime() - t0;
                        prepared.recordIslandCost(idx, elapsed);
                        recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, islands[idx],
                            elapsed, executedCpuSum, maxExecutedIsland, executedIslandCount);
                        if (reclaimedRef[idx].compareAndSet(false, true) && scopes[idx].hasPendingHostFlush()) {
                            nonEmptyRef.set(idx, scopes[idx]);
                            anyNonEmptyRef.set(true);
                        }
                    }
                }, () -> {
                    prepared.refreshOrderAndSnapshot(worldId, domain);
                    refreshedRef.set(true);
                });
                if (pool.submitFastFanout(workerCount, free) == 0) {
                    int slot;
                    while ((slot = claimHead(free.deque)) >= 0) {
                        int idx = admittedOrder[slot];
                        long t0 = System.nanoTime();
                        runInlineOrdered(islands[idx].units());
                        long elapsed = System.nanoTime() - t0;
                        prepared.recordIslandCost(idx, elapsed);
                        recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, islands[idx],
                            elapsed, executedCpuSum, maxExecutedIsland, executedIslandCount);
                        reclaimedRef[idx].set(true);
                        free.finish(1, false);
                    }
                }
            } else {
                // Separate L1_LANE islands may share chunks; orient overlapping pairs in one static
                // canonical DAG while non-overlapping lanes run concurrently under ModLaneCoordinator.
                final int[] laneOrder = prepared.staticOrder;
                FlatDagScheduler.Graph laneGraph = prepared.laneGraph(laneOrder);
                ModLaneCoordinator.DeferredQueue rejectedQueue = new ModLaneCoordinator.DeferredQueue();
                FlatDagScheduler.LaneGate laneGate = new FlatDagScheduler.LaneGate() {
                    @Override
                    public boolean isGatedNode(int nodeId) {
                        int idx = laneOrder[nodeId];
                        if (activeMask != null && !activeMask[idx]) {
                            return false;
                        }
                        return islands[idx].processMutexKeys().length > 0;
                    }

                    @Override
                    public boolean tryGate(WorkerPool targetPool, int nodeId, Runnable body) {
                        int idx = laneOrder[nodeId];
                        String[] mutexes = islands[idx].processMutexKeys();
                        if (mutexes.length == 0) {
                            return false;
                        }
                        boolean accepted = ModLaneCoordinator.submitExclusive(targetPool, mutexes, body, null);
                        if (!accepted) {
                            // Keep successors gated while the host reacquires this island's keys.
                            rejectedQueue.add(mutexes, body);
                        }
                        return true;
                    }
                };
                flatExecution = FlatDagScheduler.launchAsync(pool, laneGraph, nodeId -> {
                    int idx = laneOrder[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        return;
                    }
                    long t0 = System.nanoTime();
                    try {
                        executeIslandOnWorker(worldId, islands[idx], scopes[idx],
                            prepared.chunkDagPlan(idx), prepared, idx);
                    } finally {
                        long elapsed = System.nanoTime() - t0;
                        prepared.recordIslandCost(idx, elapsed);
                        recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, islands[idx],
                            elapsed, executedCpuSum, maxExecutedIsland, executedIslandCount);
                    }
                }, laneGate, Math.min(islandCount, pool.count()));
                return new ActiveWave(level, worldId, domain, budgetDomain, budgetTickSeq, effectiveWorkers,
                    prepared, islands, null, scopes,
                    flatExecution, null, null,
                    null, null, null, null, null, launchNanos, executedCpuSum, maxExecutedIsland,
                    executedIslandCount, null, null, rejectedQueue, deferEntered);
            }
        } catch (Throwable failure) {
            if (deferEntered) {
                CooperativeWait.exitWaveDeferral();
            }
            throw failure;
        }
        return new ActiveWave(level, worldId, domain, budgetDomain, budgetTickSeq, effectiveWorkers,
            prepared, islands, free, scopes,
            flatExecution, chunkChildScopes, islandCostAccum,
            islandReclaimed, nonEmptyBoundedScopes, anyNonEmptyBoundedScope, workerBoundedRefreshed,
            null, launchNanos, executedCpuSum, maxExecutedIsland, executedIslandCount,
            null, null, null, deferEntered);
    }

    /** Launches {@code boundedWave} and {@code laneWave} together inside one unified
     * {@link FlatDagScheduler} graph so non-overlapping L1_LANE islands execute immediately alongside
     * bounded islands without an inter-wave barrier while overlapping pairs stay ordered. */
    public static ActiveWave launchUnifiedWavesAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain,
                                                     PreparedWave boundedWave,
                                                     PreparedWave laneWave,
                                                     boolean manageDeferral) {
        return launchUnifiedWavesAsync(pool, level, domain, boundedWave, laneWave,
            manageDeferral, null, 0L);
    }

    private static StaticUnifiedGraph buildStaticUnifiedGraph(PreparedWave boundedWave,
                                                              PreparedWave laneWave) {
        SuperIsland[] bIslands = boundedWave.islands;
        SuperIsland[] lIslands = laneWave.islands;
        int bn = bIslands.length;
        int ln = lIslands.length;
        int bEpoch = boundedWave.orderEpoch();
        int[] bOrder = boundedWave.dispatchOrder().clone();
        int[] lOrder = laneWave.staticOrder;

        int flatBoundedCount = 0;
        for (int slot = 0; slot < bn; slot++) {
            int idx = bOrder[slot];
            ChunkDagPlan plan = boundedWave.chunkDagPlan(idx);
            if (plan != null) {
                flatBoundedCount += plan.chunkShards.length
                    + (plan.tailUnits != null && plan.tailUnits.length > 0 ? 1 : 0);
            } else {
                flatBoundedCount += 1;
            }
        }
        int totalNodes = flatBoundedCount + ln;
        int[] nodeIsland = new int[flatBoundedCount];
        int[] nodeShard = new int[flatBoundedCount];
        int[] islandNodeBase = new int[bn];
        int[] islandTailNode = new int[bn];
        int[] islandNodeCounts = new int[bn];
        String[] boundedFpKeys = new String[bn];
        String[] laneFpKeys = new String[ln];
        Arrays.fill(islandTailNode, -1);

        int conflictEdges = boundedWave.hasIslandConflictGraph()
            ? boundedWave.islandConflictGraph().edgeCount() : 0;
        int estEdges = Math.max(32, conflictEdges + totalNodes * 6 + ln * 16);
        it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom = new it.unimi.dsi.fastutil.ints.IntArrayList(estEdges);
        it.unimi.dsi.fastutil.ints.IntArrayList edgeTo = new it.unimi.dsi.fastutil.ints.IntArrayList(estEdges);

        int cursor = 0;
        for (int slot = 0; slot < bn; slot++) {
            int idx = bOrder[slot];
            islandNodeBase[idx] = cursor;
            boundedFpKeys[idx] = bIslands[idx].adaptiveFootprintKey();
            ChunkDagPlan plan = boundedWave.chunkDagPlan(idx);
            if (plan == null) {
                islandNodeCounts[idx] = 1;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -1;
                cursor++;
                continue;
            }
            int k = plan.chunkShards.length;
            boolean hasTail = plan.tailUnits != null && plan.tailUnits.length > 0;
            islandNodeCounts[idx] = k + (hasTail ? 1 : 0);
            int base = cursor;
            for (int s = 0; s < k; s++) {
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = s;
                cursor++;
            }
            int tailNode = -1;
            if (hasTail) {
                tailNode = cursor;
                islandTailNode[idx] = tailNode;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -2;
                cursor++;
            }
            FlatDagScheduler.Graph sub = plan.graph;
            for (int u = 0; u < k; u++) {
                int eStart = sub.edgeStart(u);
                int eEnd = sub.edgeEnd(u);
                if (eStart == eEnd) {
                    if (tailNode >= 0) {
                        edgeFrom.add(base + u);
                        edgeTo.add(tailNode);
                    }
                } else {
                    for (int e = eStart; e < eEnd; e++) {
                        edgeFrom.add(base + u);
                        edgeTo.add(base + sub.edgeTarget(e));
                    }
                }
            }
        }

        int joins = appendIslandConflictEdges(boundedWave, islandNodeBase, islandTailNode,
            edgeFrom, edgeTo, totalNodes);

        int[] seenBoundedMark = new int[bn];
        int markEpoch = 0;
        for (int ls = 0; ls < ln; ls++) {
            int li = lOrder[ls];
            laneFpKeys[li] = lIslands[li].adaptiveFootprintKey();
            int laneNode = flatBoundedCount + ls;
            LongOpenHashSet lChunks = lIslands[li].footprintChunks();
            final int epochNow = ++markEpoch;
            var lIt = lChunks.iterator();
            while (lIt.hasNext()) {
                long lChunk = lIt.nextLong();
                int lcx = ChunkPos.getX(lChunk);
                int lcz = ChunkPos.getZ(lChunk);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        boundedWave.forEachOwnerIsland(ChunkPos.asLong(lcx + dx, lcz + dz), bOwner -> {
                            if (seenBoundedMark[bOwner] != epochNow) {
                                seenBoundedMark[bOwner] = epochNow;
                                int bShards = boundedWave.chunkDagShardCount(bOwner);
                                if (bShards == 0) {
                                    edgeFrom.add(islandNodeBase[bOwner]);
                                    edgeTo.add(laneNode);
                                } else {
                                    int bBase = islandNodeBase[bOwner];
                                    long[] bKeys = boundedWave.chunkDagKeys(bOwner);
                                    for (int u = 0; u < bShards; u++) {
                                        int checkR = boundedWave.chunkDagShardRadius(bOwner, u) + 1;
                                        if (chunkOverlapsSetWithinRadius(bKeys[u], lChunks, checkR)) {
                                            edgeFrom.add(bBase + u);
                                            edgeTo.add(laneNode);
                                        }
                                    }
                                    if (islandTailNode[bOwner] >= 0
                                            && boundedWave.chunkDagTailOverlaps(bOwner, lChunks)) {
                                        edgeFrom.add(islandTailNode[bOwner]);
                                        edgeTo.add(laneNode);
                                    }
                                }
                            }
                        });
                    }
                }
            }
        }
        laneWave.appendLaneConflictEdges(lOrder, flatBoundedCount, edgeFrom, edgeTo);

        FlatDagScheduler.Graph unifiedGraph = FlatDagScheduler.Graph.buildWithBarriers(
            totalNodes + joins, edgeFrom.elements(), edgeTo.elements(), edgeFrom.size(), null, totalNodes, joins);
        return new StaticUnifiedGraph(laneWave, bEpoch, flatBoundedCount, totalNodes,
            nodeIsland, nodeShard, islandNodeCounts, lOrder, boundedFpKeys, laneFpKeys, unifiedGraph);
    }

    /** Launches {@code boundedWave} and {@code laneWave} together with optional bounded island mask. */
    public static ActiveWave launchUnifiedWavesAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain,
                                                     PreparedWave boundedWave,
                                                     PreparedWave laneWave,
                                                     boolean manageDeferral,
                                                     boolean[] activeMask,
                                                     long budgetTickSeq) {
        return launchUnifiedWavesAsync(pool, level, domain, boundedWave, laneWave,
            manageDeferral, activeMask, null, budgetTickSeq);
    }

    /** Launches {@code boundedWave} and {@code laneWave} together with optional bounded and lane masks. */
    public static ActiveWave launchUnifiedWavesAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain,
                                                     PreparedWave boundedWave,
                                                     PreparedWave laneWave,
                                                     boolean manageDeferral,
                                                     boolean[] activeMask,
                                                     boolean[] laneActiveMask,
                                                     long budgetTickSeq) {
        if (laneWave == null || laneWave.islands.length == 0) {
            return launchPreparedWaveAsync(pool, level, domain, boundedWave, manageDeferral,
                activeMask, budgetTickSeq);
        }
        if (boundedWave == null || boundedWave.islands.length == 0) {
            return launchPreparedWaveAsync(pool, level, domain, laneWave, manageDeferral,
                laneActiveMask, budgetTickSeq);
        }
        if (pool == null || !pool.accepting() || pool.count() < 1 || ModWaveScope.active()) {
            return null;
        }
        SuperIsland[] bIslands = boundedWave.islands;
        SuperIsland[] lIslands = laneWave.islands;
        int bn = bIslands.length;
        int ln = lIslands.length;
        String worldId = level != null ? level.dimension().location().toString() : boundedWave.worldId;
        long gameTime = level != null ? level.getGameTime() : 0L;

        StaticUnifiedGraph skeleton = boundedWave.getOrBuildUnifiedGraph(laneWave);
        final int flatBoundedCount = skeleton.flatBoundedCount;
        final int totalNodes = skeleton.totalNodes;
        final int[] nodeIsland = skeleton.nodeIsland;
        final int[] nodeShard = skeleton.nodeShard;
        final int[] laneIslandAtSlot = skeleton.laneIslandAtSlot;

        ModWaveScope.WaveClaimBoard claimBoard = ModWaveScope.WaveClaimBoard.forWaves(
            worldId, boundedWave, laneWave);
        ModWaveScope[] bScopes = new ModWaveScope[bn];
        AtomicInteger[] islandRemainingNodes = new AtomicInteger[bn];
        AtomicBoolean[] islandReclaimed = new AtomicBoolean[bn];
        for (int i = 0; i < bn; i++) {
            SuperIsland island = bIslands[i];
            bScopes[i] = new ModWaveScope(level, worldId, i, skeleton.boundedFootprintKeys[i],
                island.primaryCircuitGroup(), domain, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
            islandRemainingNodes[i] = new AtomicInteger(skeleton.islandNodeCounts[i]);
            islandReclaimed[i] = new AtomicBoolean();
        }
        ModWaveScope[] lScopes = new ModWaveScope[ln];
        for (int i = 0; i < ln; i++) {
            SuperIsland island = lIslands[i];
            lScopes[i] = new ModWaveScope(level, worldId, bn + i, skeleton.laneFootprintKeys[i],
                island.primaryCircuitGroup(), domain, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }

        AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes = new AtomicReferenceArray<>(bn);
        AtomicBoolean anyNonEmptyBoundedScope = new AtomicBoolean();
        AtomicBoolean workerBoundedRefreshed = new AtomicBoolean();
        AtomicBoolean workerLaneRefreshed = new AtomicBoolean();
        AtomicBoolean anyLaneRejected = new AtomicBoolean();
        ModWaveScope[][] chunkChildScopes = boundedWave.hasAnyChunkDagPlan() ? new ModWaveScope[bn][] : null;
        AtomicLong[] islandCostAccum = boundedWave.hasAnyChunkDagPlan() ? new AtomicLong[bn] : null;
        if (chunkChildScopes != null) {
            for (int i = 0; i < bn; i++) {
                ChunkDagPlan plan = boundedWave.chunkDagPlan(i);
                if (plan != null) {
                    int k = plan.chunkShards.length;
                    ModWaveScope[] children = new ModWaveScope[k];
                    for (int s = 0; s < k; s++) {
                        children[s] = plan.forkScope(bScopes[i], s);
                    }
                    chunkChildScopes[i] = children;
                    islandCostAccum[i] = new AtomicLong();
                }
            }
        }

        int admittedBounded = 0;
        if (activeMask == null) {
            admittedBounded = bn;
        } else {
            for (int i = 0; i < bn; i++) {
                if (activeMask[i]) {
                    admittedBounded++;
                }
            }
        }
        int admittedLane = 0;
        if (laneActiveMask == null) {
            admittedLane = ln;
        } else {
            for (int i = 0; i < ln; i++) {
                if (laneActiveMask[i]) {
                    admittedLane++;
                }
            }
        }
        WAVES_EXECUTED.incrementAndGet();
        ISLANDS_EXECUTED.addAndGet(admittedBounded + admittedLane);
        boolean deferEntered = manageDeferral && CooperativeWait.enterWaveDeferral();
        FlatDagScheduler.Graph unifiedGraph = skeleton.unifiedGraph;
        ModLaneCoordinator.DeferredQueue laneRejected = new ModLaneCoordinator.DeferredQueue();
        final int boundedNodesFinal = flatBoundedCount;
        final int budgetDomain = budgetDomainOf(domain);
        final int effectiveWorkers = Math.max(1, pool.count());
        long launchNanos = budgetDomain >= 0 ? System.nanoTime() : 0L;
        final AtomicLong executedCpuSum = budgetDomain >= 0 ? new AtomicLong() : null;
        final AtomicLong maxExecutedIsland = budgetDomain >= 0 ? new AtomicLong() : null;
        final AtomicInteger executedIslandCount = budgetDomain >= 0 ? new AtomicInteger() : null;
        FlatDagScheduler.LaneGate laneGate = new FlatDagScheduler.LaneGate() {
            @Override
            public boolean isGatedNode(int nodeId) {
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        return false;
                    }
                    return nodeShard[nodeId] == -1 && bIslands[idx].processMutexKeys().length > 0;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = laneIslandAtSlot[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    return false;
                }
                return lIslands[li].processMutexKeys().length > 0;
            }

            @Override
            public boolean tryGate(WorkerPool targetPool, int nodeId, Runnable body) {
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        return false;
                    }
                    int shard = nodeShard[nodeId];
                    if (shard == -1 && bIslands[idx].processMutexKeys().length > 0) {
                        boolean accepted = ModLaneCoordinator.submitExclusive(
                            targetPool, bIslands[idx].processMutexKeys(), body, null);
                        if (!accepted) {
                            anyLaneRejected.set(true);
                            laneRejected.add(bIslands[idx].processMutexKeys(), body);
                        }
                        return true;
                    }
                    return false;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = laneIslandAtSlot[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    return false;
                }
                String[] mutexes = lIslands[li].processMutexKeys();
                if (mutexes.length == 0) {
                    return false;
                }
                boolean accepted = ModLaneCoordinator.submitExclusive(targetPool, mutexes, body, null);
                if (!accepted) {
                    anyLaneRejected.set(true);
                    laneRejected.add(mutexes, body);
                }
                return true;
            }
        };
        final ModWaveScope[][] childScopesRef = chunkChildScopes;
        final AtomicLong[] costAccumRef = islandCostAccum;
        FlatDagScheduler.Execution flatExecution;
        try {
            flatExecution = FlatDagScheduler.launchAsync(pool, unifiedGraph, nodeId -> {
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            islandReclaimed[idx].set(true);
                        }
                        return;
                    }
                    int shard = nodeShard[nodeId];
                    long t0 = System.nanoTime();
                    try {
                        if (shard == -1) {
                            executeIslandOnWorker(worldId, bIslands[idx], bScopes[idx]);
                        } else if (shard >= 0) {
                            executeChunkDagShardOnCurrentThread(worldId, boundedWave, idx, shard,
                                childScopesRef[idx][shard]);
                        } else {
                            executeChunkDagTailOnCurrentThread(worldId, boundedWave, idx, bScopes[idx]);
                        }
                    } finally {
                        long elapsed = System.nanoTime() - t0;
                        if (shard >= 0) {
                            boundedWave.recordShardCostExternal(idx, shard, elapsed);
                        }
                        AtomicLong acc = costAccumRef != null ? costAccumRef[idx] : null;
                        if (acc != null) {
                            acc.addAndGet(elapsed);
                        } else {
                            boundedWave.recordIslandCost(idx, elapsed);
                        }
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            long islandTotal = acc != null ? acc.get() : elapsed;
                            if (acc != null && islandTotal > 0L) {
                                boundedWave.recordIslandCost(idx, islandTotal);
                            }
                            recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, bIslands[idx],
                                islandTotal, executedCpuSum, maxExecutedIsland, executedIslandCount);
                            if (islandReclaimed[idx].compareAndSet(false, true)) {
                                if (childScopesRef != null && childScopesRef[idx] != null) {
                                    ModWaveScope[] children = childScopesRef[idx];
                                    ModWaveScope parent = bScopes[idx];
                                    for (int s = 0; s < children.length; s++) {
                                        parent.mergeSubShard(children[s]);
                                    }
                                }
                                if (bScopes[idx].hasPendingHostFlush()) {
                                    nonEmptyBoundedScopes.set(idx, bScopes[idx]);
                                    anyNonEmptyBoundedScope.set(true);
                                }
                            }
                        }
                    }
                    return;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = laneIslandAtSlot[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    return;
                }
                long t0 = System.nanoTime();
                try {
                    executeIslandOnWorker(worldId, lIslands[li], lScopes[li]);
                } finally {
                    long elapsed = System.nanoTime() - t0;
                    laneWave.recordIslandCost(li, elapsed);
                    recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, lIslands[li],
                        elapsed, executedCpuSum, maxExecutedIsland, executedIslandCount);
                }
            }, laneGate, Math.min(totalNodes, pool.count()), null, () -> {
                boundedWave.refreshOrderAndSnapshot(worldId, domain);
                workerBoundedRefreshed.set(true);
                if (!anyLaneRejected.get() && laneRejected.isEmpty()) {
                    laneWave.refreshOrderAndSnapshot(worldId, domain);
                    workerLaneRefreshed.set(true);
                }
            });
        } catch (Throwable failure) {
            if (deferEntered) {
                CooperativeWait.exitWaveDeferral();
            }
            throw failure;
        }
        return new ActiveWave(level, worldId, domain, budgetDomain, budgetTickSeq, effectiveWorkers,
            boundedWave, bIslands, null, bScopes,
            flatExecution,
            chunkChildScopes, islandCostAccum, islandReclaimed, nonEmptyBoundedScopes,
            anyNonEmptyBoundedScope, workerBoundedRefreshed, workerLaneRefreshed, launchNanos,
            executedCpuSum, maxExecutedIsland, executedIslandCount,
            laneWave, lScopes, laneRejected, deferEntered);
    }

    /** Callback hooks for vanilla entity clusters fused into the unified Entity FlatDagScheduler. */
    public interface UnifiedEntityClusterCallbacks {
        void runCluster(int clusterIdx);

        default void onModIslandComplete(boolean isLane, int islandIdx, boolean hasPendingHostFlush) {
        }
    }

    /** Builds the CSR dependency graph fusing bounded Mod islands, lane Mod islands, and vanilla
     * entity clusters with exact radius=1 (3x3) local edges, multi-leaf ChunkDagPlan exit edges,
     * and zero-allocation per-cluster edge deduplication. */
    static FlatDagScheduler.Graph buildUnifiedEntityDagGraph(
            PreparedWave boundedWave, PreparedWave laneWave,
            int flatBoundedCount, int[] islandNodeBase, int[] islandTailNode,
            int[] laneOrder, int[] laneSlotOfIsland,
            int vanillaClusterCount, long[][] vanillaClusterChunks,
            it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom,
            it.unimi.dsi.fastutil.ints.IntArrayList edgeTo, int joins) {
        int bn = boundedWave != null ? boundedWave.islands.length : 0;
        int ln = laneWave != null ? laneWave.islands.length : 0;
        int modLaneTotal = flatBoundedCount + ln;
        int totalNodes = modLaneTotal + vanillaClusterCount;

        int[] seenBoundedMark = bn > 0 ? new int[bn] : null;
        int[] seenLaneSlotMark = ln > 0 ? new int[ln] : null;
        int markEpoch = 0;

        for (int v = 0; v < vanillaClusterCount; v++) {
            long[] chunks = vanillaClusterChunks[v];
            if (chunks == null || chunks.length == 0) {
                continue;
            }
            int nodeV = modLaneTotal + v;
            final int epochNow = ++markEpoch;
            for (int c = 0; c < chunks.length; c++) {
                long ck = chunks[c];
                int cx = ChunkPos.getX(ck);
                int cz = ChunkPos.getZ(ck);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        long nck = ChunkPos.asLong(cx + dx, cz + dz);
                        if (boundedWave != null) {
                            boundedWave.forEachOwnerIsland(nck, bOwner -> {
                                if (seenBoundedMark[bOwner] != epochNow) {
                                    seenBoundedMark[bOwner] = epochNow;
                                    ChunkDagPlan plan = boundedWave.chunkDagPlan(bOwner);
                                    if (plan == null) {
                                        edgeFrom.add(islandNodeBase[bOwner]);
                                        edgeTo.add(nodeV);
                                    } else {
                                        int base = islandNodeBase[bOwner];
                                        int shards = plan.chunkShards.length;
                                        long[] bKeys = boundedWave.chunkDagKeys(bOwner);
                                        boolean addedAny = false;
                                        for (int s = 0; s < shards; s++) {
                                            int checkR = boundedWave.chunkDagShardRadius(bOwner, s) + 1;
                                            if (chunkOverlapsArrayWithinRadius(bKeys[s], chunks, checkR)) {
                                                edgeFrom.add(base + s);
                                                edgeTo.add(nodeV);
                                                addedAny = true;
                                            }
                                        }
                                        int tailNode = islandTailNode[bOwner];
                                        if (tailNode >= 0
                                                && (!addedAny || chunkDagTailOverlapsArray(boundedWave, bOwner, chunks))) {
                                            edgeFrom.add(tailNode);
                                            edgeTo.add(nodeV);
                                            addedAny = true;
                                        }
                                        if (!addedAny) {
                                            for (int s = 0; s < shards; s++) {
                                                if (plan.graph.isLeaf(s)) {
                                                    edgeFrom.add(base + s);
                                                    edgeTo.add(nodeV);
                                                }
                                            }
                                        }
                                    }
                                }
                            });
                        }
                        if (laneWave != null) {
                            laneWave.forEachOwnerIsland(nck, lOwner -> {
                                int ls = laneSlotOfIsland[lOwner];
                                if (ls >= 0 && seenLaneSlotMark[ls] != epochNow) {
                                    seenLaneSlotMark[ls] = epochNow;
                                    edgeFrom.add(flatBoundedCount + ls);
                                    edgeTo.add(nodeV);
                                }
                            });
                        }
                    }
                }
            }
        }
        return FlatDagScheduler.Graph.buildWithBarriers(totalNodes + joins, edgeFrom.elements(), edgeTo.elements(),
            edgeFrom.size(), null, totalNodes, joins);
    }

    /** Launches bounded Mod entity islands, lane Mod entity islands, and vanilla entity clusters
     * inside one unified {@link FlatDagScheduler} graph so disjoint vanilla clusters execute at
     * t=0 and overlapping clusters fire immediately as their local Mod island finishes. */
    public static ActiveWave launchUnifiedEntityDagAsync(
            WorkerPool pool, ServerLevel level,
            PreparedWave boundedWave, PreparedWave laneWave,
            boolean manageDeferral, boolean[] activeMask, boolean[] laneActiveMask,
            long budgetTickSeq, int vanillaClusterCount, long[][] vanillaClusterChunks,
            UnifiedEntityClusterCallbacks callbacks) {
        if (pool == null || !pool.accepting() || pool.count() < 1 || ModWaveScope.active()
                || (boundedWave == null && laneWave == null) || vanillaClusterCount <= 0) {
            return null;
        }
        SuperIsland[] bIslands = boundedWave != null ? boundedWave.islands : new SuperIsland[0];
        SuperIsland[] lIslands = laneWave != null ? laneWave.islands : new SuperIsland[0];
        int bn = bIslands.length;
        int ln = lIslands.length;
        if (bn == 0 && ln == 0) {
            return null;
        }
        String worldId = level != null ? level.dimension().location().toString()
            : (boundedWave != null ? boundedWave.worldId : laneWave.worldId);
        long gameTime = level != null ? level.getGameTime() : 0L;

        int[] bOrder = bn > 0 ? boundedWave.dispatchOrder().clone() : new int[0];
        int[] lOrder = ln > 0 ? laneWave.staticOrder : new int[0];
        int[] laneSlotOfIsland = new int[ln];
        for (int ls = 0; ls < ln; ls++) {
            laneSlotOfIsland[lOrder[ls]] = ls;
        }

        int flatBoundedCount = 0;
        for (int slot = 0; slot < bn; slot++) {
            int idx = bOrder[slot];
            ChunkDagPlan plan = boundedWave.chunkDagPlan(idx);
            if (plan != null) {
                flatBoundedCount += plan.chunkShards.length
                    + (plan.tailUnits != null && plan.tailUnits.length > 0 ? 1 : 0);
            } else {
                flatBoundedCount += 1;
            }
        }
        int modLaneTotal = flatBoundedCount + ln;
        int totalNodes = modLaneTotal + vanillaClusterCount;

        int[] nodeIsland = new int[flatBoundedCount];
        int[] nodeShard = new int[flatBoundedCount];
        int[] islandNodeBase = new int[bn];
        int[] islandTailNode = new int[bn];
        int[] islandNodeCounts = new int[bn];
        String[] boundedFpKeys = new String[bn];
        String[] laneFpKeys = new String[ln];
        Arrays.fill(islandTailNode, -1);

        int conflictEdges = boundedWave != null && boundedWave.hasIslandConflictGraph()
            ? boundedWave.islandConflictGraph().edgeCount() : 0;
        int estEdges = Math.max(32, conflictEdges + totalNodes * 4 + ln * 8);
        it.unimi.dsi.fastutil.ints.IntArrayList edgeFrom = new it.unimi.dsi.fastutil.ints.IntArrayList(estEdges);
        it.unimi.dsi.fastutil.ints.IntArrayList edgeTo = new it.unimi.dsi.fastutil.ints.IntArrayList(estEdges);

        int cursor = 0;
        for (int slot = 0; slot < bn; slot++) {
            int idx = bOrder[slot];
            islandNodeBase[idx] = cursor;
            boundedFpKeys[idx] = bIslands[idx].adaptiveFootprintKey();
            ChunkDagPlan plan = boundedWave.chunkDagPlan(idx);
            if (plan == null) {
                islandNodeCounts[idx] = 1;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -1;
                cursor++;
                continue;
            }
            int k = plan.chunkShards.length;
            boolean hasTail = plan.tailUnits != null && plan.tailUnits.length > 0;
            islandNodeCounts[idx] = k + (hasTail ? 1 : 0);
            int base = cursor;
            for (int s = 0; s < k; s++) {
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = s;
                cursor++;
            }
            int tailNode = -1;
            if (hasTail) {
                tailNode = cursor;
                islandTailNode[idx] = tailNode;
                nodeIsland[cursor] = idx;
                nodeShard[cursor] = -2;
                cursor++;
            }
            FlatDagScheduler.Graph sub = plan.graph;
            for (int u = 0; u < k; u++) {
                int eStart = sub.edgeStart(u);
                int eEnd = sub.edgeEnd(u);
                if (eStart == eEnd) {
                    if (tailNode >= 0) {
                        edgeFrom.add(base + u);
                        edgeTo.add(tailNode);
                    }
                } else {
                    for (int e = eStart; e < eEnd; e++) {
                        edgeFrom.add(base + u);
                        edgeTo.add(base + sub.edgeTarget(e));
                    }
                }
            }
        }
        int joins = appendIslandConflictEdges(boundedWave, islandNodeBase, islandTailNode,
            edgeFrom, edgeTo, totalNodes);

        int[] seenBoundedForLane = bn > 0 ? new int[bn] : null;
        int laneMarkEpoch = 0;
        for (int ls = 0; ls < ln; ls++) {
            int li = lOrder[ls];
            laneFpKeys[li] = lIslands[li].adaptiveFootprintKey();
            int laneNode = flatBoundedCount + ls;
            LongOpenHashSet lChunks = lIslands[li].footprintChunks();
            if (boundedWave != null) {
                final int epochNow = ++laneMarkEpoch;
                var lIt = lChunks.iterator();
                while (lIt.hasNext()) {
                    long lChunk = lIt.nextLong();
                    int lcx = ChunkPos.getX(lChunk);
                    int lcz = ChunkPos.getZ(lChunk);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            boundedWave.forEachOwnerIsland(ChunkPos.asLong(lcx + dx, lcz + dz), bOwner -> {
                                if (seenBoundedForLane[bOwner] != epochNow) {
                                    seenBoundedForLane[bOwner] = epochNow;
                                    int bShards = boundedWave.chunkDagShardCount(bOwner);
                                    if (bShards == 0) {
                                        edgeFrom.add(islandNodeBase[bOwner]);
                                        edgeTo.add(laneNode);
                                    } else {
                                        int bBase = islandNodeBase[bOwner];
                                        long[] bKeys = boundedWave.chunkDagKeys(bOwner);
                                        for (int u = 0; u < bShards; u++) {
                                            int checkR = boundedWave.chunkDagShardRadius(bOwner, u) + 1;
                                            if (chunkOverlapsSetWithinRadius(bKeys[u], lChunks, checkR)) {
                                                edgeFrom.add(bBase + u);
                                                edgeTo.add(laneNode);
                                            }
                                        }
                                        if (islandTailNode[bOwner] >= 0
                                                && boundedWave.chunkDagTailOverlaps(bOwner, lChunks)) {
                                            edgeFrom.add(islandTailNode[bOwner]);
                                            edgeTo.add(laneNode);
                                        }
                                    }
                                }
                            });
                        }
                    }
                }
            }
        }

        if (ln > 1) {
            laneWave.appendLaneConflictEdges(lOrder, flatBoundedCount, edgeFrom, edgeTo);
        }
        FlatDagScheduler.Graph unifiedGraph = buildUnifiedEntityDagGraph(
            boundedWave, laneWave, flatBoundedCount, islandNodeBase, islandTailNode,
            lOrder, laneSlotOfIsland, vanillaClusterCount, vanillaClusterChunks, edgeFrom, edgeTo, joins);

        ModWaveScope.WaveClaimBoard claimBoard = (boundedWave != null && laneWave != null)
            ? ModWaveScope.WaveClaimBoard.forWaves(worldId, boundedWave, laneWave)
            : new ModWaveScope.WaveClaimBoard(worldId,
                boundedWave != null ? boundedWave.declaredOwner : laneWave.declaredOwner);

        ModWaveScope[] bScopes = new ModWaveScope[bn];
        AtomicInteger[] islandRemainingNodes = new AtomicInteger[bn];
        AtomicBoolean[] islandReclaimed = new AtomicBoolean[bn];
        for (int i = 0; i < bn; i++) {
            SuperIsland island = bIslands[i];
            bScopes[i] = new ModWaveScope(level, worldId, i, boundedFpKeys[i],
                island.primaryCircuitGroup(), ModDomain.Kind.ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
            islandRemainingNodes[i] = new AtomicInteger(islandNodeCounts[i]);
            islandReclaimed[i] = new AtomicBoolean();
        }
        ModWaveScope[] lScopes = new ModWaveScope[ln];
        for (int i = 0; i < ln; i++) {
            SuperIsland island = lIslands[i];
            lScopes[i] = new ModWaveScope(level, worldId, bn + i, laneFpKeys[i],
                island.primaryCircuitGroup(), ModDomain.Kind.ENTITY, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }

        AtomicReferenceArray<ModWaveScope> nonEmptyBoundedScopes = new AtomicReferenceArray<>(bn);
        AtomicBoolean anyNonEmptyBoundedScope = new AtomicBoolean();
        AtomicBoolean workerBoundedRefreshed = new AtomicBoolean();
        AtomicBoolean workerLaneRefreshed = new AtomicBoolean();
        AtomicBoolean anyLaneRejected = new AtomicBoolean();
        ModWaveScope[][] chunkChildScopes = (boundedWave != null && boundedWave.hasAnyChunkDagPlan())
            ? new ModWaveScope[bn][] : null;
        AtomicLong[] islandCostAccum = chunkChildScopes != null ? new AtomicLong[bn] : null;
        if (chunkChildScopes != null) {
            for (int i = 0; i < bn; i++) {
                ChunkDagPlan plan = boundedWave.chunkDagPlan(i);
                if (plan != null) {
                    int k = plan.chunkShards.length;
                    ModWaveScope[] children = new ModWaveScope[k];
                    for (int s = 0; s < k; s++) {
                        children[s] = plan.forkScope(bScopes[i], s);
                    }
                    chunkChildScopes[i] = children;
                    islandCostAccum[i] = new AtomicLong();
                }
            }
        }

        WAVES_EXECUTED.incrementAndGet();
        ISLANDS_EXECUTED.addAndGet(bn + ln);
        boolean deferEntered = manageDeferral && CooperativeWait.enterWaveDeferral();
        ModLaneCoordinator.DeferredQueue laneRejected = new ModLaneCoordinator.DeferredQueue();
        final int boundedNodesFinal = flatBoundedCount;
        final int modLaneTotalFinal = modLaneTotal;
        final int budgetDomain = RegionBudgetScheduler.DOMAIN_ENTITY;
        final int effectiveWorkers = Math.max(1, pool.count());
        long launchNanos = System.nanoTime();
        final AtomicLong executedCpuSum = new AtomicLong();
        final AtomicLong maxExecutedIsland = new AtomicLong();
        final AtomicInteger executedIslandCount = new AtomicInteger();

        FlatDagScheduler.LaneGate laneGate = new FlatDagScheduler.LaneGate() {
            @Override
            public boolean isGatedNode(int nodeId) {
                if (nodeId >= modLaneTotalFinal) {
                    return false;
                }
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        return false;
                    }
                    return nodeShard[nodeId] == -1 && bIslands[idx].processMutexKeys().length > 0;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = lOrder[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    return false;
                }
                return lIslands[li].processMutexKeys().length > 0;
            }

            @Override
            public boolean tryGate(WorkerPool targetPool, int nodeId, Runnable body) {
                if (nodeId >= modLaneTotalFinal) {
                    return false;
                }
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        return false;
                    }
                    int shard = nodeShard[nodeId];
                    if (shard == -1 && bIslands[idx].processMutexKeys().length > 0) {
                        boolean accepted = ModLaneCoordinator.submitExclusive(
                            targetPool, bIslands[idx].processMutexKeys(), body, null);
                        if (!accepted) {
                            anyLaneRejected.set(true);
                            laneRejected.add(bIslands[idx].processMutexKeys(), body);
                        }
                        return true;
                    }
                    return false;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = lOrder[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    return false;
                }
                String[] mutexes = lIslands[li].processMutexKeys();
                if (mutexes.length == 0) {
                    return false;
                }
                boolean accepted = ModLaneCoordinator.submitExclusive(targetPool, mutexes, body, null);
                if (!accepted) {
                    anyLaneRejected.set(true);
                    laneRejected.add(mutexes, body);
                }
                return true;
            }
        };

        final ModWaveScope[][] childScopesRef = chunkChildScopes;
        final AtomicLong[] costAccumRef = islandCostAccum;
        FlatDagScheduler.Execution flatExecution;
        try {
            flatExecution = FlatDagScheduler.launchAsync(pool, unifiedGraph, nodeId -> {
                if (nodeId >= modLaneTotalFinal) {
                    callbacks.runCluster(nodeId - modLaneTotalFinal);
                    return;
                }
                if (nodeId < boundedNodesFinal) {
                    int idx = nodeIsland[nodeId];
                    if (activeMask != null && !activeMask[idx]) {
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            islandReclaimed[idx].set(true);
                            callbacks.onModIslandComplete(false, idx, false);
                        }
                        return;
                    }
                    int shard = nodeShard[nodeId];
                    long t0 = System.nanoTime();
                    try {
                        if (shard == -1) {
                            executeIslandOnWorker(worldId, bIslands[idx], bScopes[idx]);
                        } else if (shard >= 0) {
                            executeChunkDagShardOnCurrentThread(worldId, boundedWave, idx, shard,
                                childScopesRef[idx][shard]);
                        } else {
                            executeChunkDagTailOnCurrentThread(worldId, boundedWave, idx, bScopes[idx]);
                        }
                    } finally {
                        long elapsed = System.nanoTime() - t0;
                        if (shard >= 0) {
                            boundedWave.recordShardCostExternal(idx, shard, elapsed);
                        }
                        AtomicLong acc = costAccumRef != null ? costAccumRef[idx] : null;
                        if (acc != null) {
                            acc.addAndGet(elapsed);
                        } else {
                            boundedWave.recordIslandCost(idx, elapsed);
                        }
                        if (islandRemainingNodes[idx].decrementAndGet() == 0) {
                            long islandTotal = acc != null ? acc.get() : elapsed;
                            if (acc != null && islandTotal > 0L) {
                                boundedWave.recordIslandCost(idx, islandTotal);
                            }
                            recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, bIslands[idx],
                                islandTotal, executedCpuSum, maxExecutedIsland, executedIslandCount);
                            boolean pendingFlush = false;
                            if (islandReclaimed[idx].compareAndSet(false, true)) {
                                if (childScopesRef != null && childScopesRef[idx] != null) {
                                    ModWaveScope[] children = childScopesRef[idx];
                                    ModWaveScope parent = bScopes[idx];
                                    for (int s = 0; s < children.length; s++) {
                                        parent.mergeSubShard(children[s]);
                                    }
                                }
                                pendingFlush = bScopes[idx].hasPendingHostFlush();
                                if (pendingFlush) {
                                    nonEmptyBoundedScopes.set(idx, bScopes[idx]);
                                    anyNonEmptyBoundedScope.set(true);
                                }
                            }
                            callbacks.onModIslandComplete(false, idx, pendingFlush);
                        }
                    }
                    return;
                }
                int ls = nodeId - boundedNodesFinal;
                int li = lOrder[ls];
                if (laneActiveMask != null && !laneActiveMask[li]) {
                    callbacks.onModIslandComplete(true, li, false);
                    return;
                }
                long t0 = System.nanoTime();
                try {
                    executeIslandOnWorker(worldId, lIslands[li], lScopes[li]);
                } finally {
                    long elapsed = System.nanoTime() - t0;
                    laneWave.recordIslandCost(li, elapsed);
                    recordExecutedIslandForBudget(worldId, budgetDomain, budgetTickSeq, lIslands[li],
                        elapsed, executedCpuSum, maxExecutedIsland, executedIslandCount);
                    callbacks.onModIslandComplete(true, li, lScopes[li].hasPendingHostFlush());
                }
            }, laneGate, Math.min(totalNodes, pool.count()), null, () -> {
                if (boundedWave != null) {
                    boundedWave.refreshOrderAndSnapshot(worldId, ModDomain.Kind.ENTITY);
                    workerBoundedRefreshed.set(true);
                }
                if (laneWave != null && !anyLaneRejected.get() && laneRejected.isEmpty()) {
                    laneWave.refreshOrderAndSnapshot(worldId, ModDomain.Kind.ENTITY);
                    workerLaneRefreshed.set(true);
                }
            });
        } catch (Throwable failure) {
            if (deferEntered) {
                CooperativeWait.exitWaveDeferral();
            }
            throw failure;
        }
        return new ActiveWave(level, worldId, ModDomain.Kind.ENTITY, budgetDomain, budgetTickSeq,
            effectiveWorkers, boundedWave, bIslands, null, bScopes,
            flatExecution,
            chunkChildScopes, islandCostAccum, islandReclaimed, nonEmptyBoundedScopes,
            anyNonEmptyBoundedScope, workerBoundedRefreshed, workerLaneRefreshed, launchNanos,
            executedCpuSum, maxExecutedIsland, executedIslandCount,
            laneWave, lScopes, laneRejected, deferEntered);
    }

    /** Returns true when {@code a} and {@code b} share any chunk within Chebyshev distance 1. */
    public static boolean footprintsOverlapWithinOne(LongOpenHashSet a, LongOpenHashSet b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        LongOpenHashSet small = a.size() <= b.size() ? a : b;
        LongOpenHashSet large = small == a ? b : a;
        var it = small.iterator();
        while (it.hasNext()) {
            long ck = it.nextLong();
            int cx = ChunkPos.getX(ck);
            int cz = ChunkPos.getZ(ck);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (large.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Returns true when any chunk in {@code chunks} is within {@code radius} Chebyshev chunks of {@code chunkKey}. */
    private static boolean chunkOverlapsArrayWithinRadius(long chunkKey, long[] chunks, int radius) {
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        for (int i = 0; i < chunks.length; i++) {
            long ck = chunks[i];
            if (Math.abs(ChunkPos.getX(ck) - cx) <= radius && Math.abs(ChunkPos.getZ(ck) - cz) <= radius) {
                return true;
            }
        }
        return false;
    }

    private static boolean chunkDagTailOverlapsArray(PreparedWave wave, int islandIdx, long[] chunks) {
        ChunkDagPlan plan = wave.chunkDagPlan(islandIdx);
        if (plan == null || plan.tailUnits == null || plan.tailUnits.length == 0) {
            return false;
        }
        for (int i = 0; i < plan.tailUnits.length; i++) {
            WorkUnit u = plan.tailUnits[i];
            int checkR = Math.max(1, u.haloRadius() + 1);
            long[] unitChunks = u.initialChunks();
            for (int c = 0; c < unitChunks.length; c++) {
                if (chunkOverlapsArrayWithinRadius(unitChunks[c], chunks, checkR)) {
                    return true;
                }
            }
        }
        if (plan.tailExtraChunks != null) {
            for (int c = 0; c < plan.tailExtraChunks.length; c++) {
                if (chunkOverlapsArrayWithinRadius(plan.tailExtraChunks[c], chunks, 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Returns true when any chunk within {@code radius} Chebyshev chunks of {@code chunkKey} is in {@code chunks}. */
    public static boolean chunkOverlapsSetWithinRadius(long chunkKey, LongOpenHashSet chunks, int radius) {
        if (chunks == null || chunks.isEmpty()) {
            return false;
        }
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (chunks.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Executes a pre-partitioned {@link PreparedWave} on {@code pool} with optional host-thread
     * overlap work whose chunks are provably disjoint from every island in {@code prepared}. */
    public static void runPreparedWaveOnPool(WorkerPool pool, ServerLevel level,
                                             ModDomain.Kind domain, PreparedWave prepared,
                                             Runnable hostOverlapWork) {
        runPreparedWaveOnPool(pool, level, domain, prepared, hostOverlapWork, null, 0L);
    }

    /** Executes a pre-partitioned {@link PreparedWave} on {@code pool} with optional host overlap and island mask. */
    public static void runPreparedWaveOnPool(WorkerPool pool, ServerLevel level,
                                             ModDomain.Kind domain, PreparedWave prepared,
                                             Runnable hostOverlapWork,
                                             boolean[] activeMask, long budgetTickSeq) {
        if (prepared == null || prepared.islands.length == 0) {
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        SuperIsland[] islands = prepared.islands;
        int islandCount = islands.length;
        boolean canParallel = pool != null && pool.accepting() && !ModWaveScope.active()
            && ((islandCount > 1 && pool.count() > 1)
                || (islandCount == 1 && pool.count() > 1 && prepared.chunkDagPlan(0) != null)
                || (islandCount == 1 && hostOverlapWork != null && pool.count() >= 1));
        if (!canParallel) {
            int budgetDomain = budgetDomainOf(domain);
            long inlineStart = budgetDomain >= 0 ? System.nanoTime() : 0L;
            int executedIslands = 0;
            String worldId = level != null ? level.dimension().location().toString() : prepared.worldId;
            for (int i = 0; i < islandCount; i++) {
                if (activeMask != null && !activeMask[i]) {
                    continue;
                }
                long t0 = System.nanoTime();
                runInlineOrdered(islands[i].units());
                long elapsed = System.nanoTime() - t0;
                prepared.recordIslandCost(i, elapsed);
                executedIslands++;
                if (budgetDomain >= 0 && elapsed > 0L) {
                    SuperIsland isl = islands[i];
                    RegionBudgetScheduler.recordIslandActual(worldId, budgetDomain, budgetTickSeq,
                        isl.anchorChunk(), isl.budgetFingerprint(), isl.budgetLabel(), elapsed);
                }
            }
            if (budgetDomain >= 0 && executedIslands > 0 && inlineStart > 0L) {
                RegionBudgetScheduler.recordWaveWallClock(worldId, budgetDomain, System.nanoTime() - inlineStart);
            }
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        ActiveWave active = launchPreparedWaveAsync(pool, level, domain, prepared, true,
            activeMask, budgetTickSeq);
        if (active == null) {
            for (int i = 0; i < islandCount; i++) {
                if (activeMask == null || activeMask[i]) {
                    runInlineOrdered(islands[i].units());
                }
            }
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        try {
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
        } finally {
            active.awaitAndFinishOnHost();
        }
    }

    private static void runHomogeneousWaveOnPool(WorkerPool pool, ServerLevel level,
                                                 ModDomain.Kind domain, List<WorkUnit> units) {
        if (units.isEmpty()) {
            return;
        }
        String worldId = level != null ? level.dimension().location().toString() : units.get(0).worldId();
        PreparedWave prepared = prepareWave(worldId, units);
        runPreparedWaveOnPool(pool, level, domain, prepared);
    }

    /** Convenience entry point for Type II central EventBus loops (e.g. MineColonies ColonyManager,
     * AE2 TickHandler) reusing the exact same dual-key union-find engine and write guard. */
    public static void runCentralHubWave(ServerLevel level, List<WorkUnit> units) {
        runWave(level, ModDomain.Kind.CENTRAL_HUB, units);
    }

    /** Returns read-only wave execution statistics. */
    public static Stats stats() {
        return new Stats(
            WAVES_EXECUTED.get(),
            ISLANDS_EXECUTED.get(),
            UNITS_EXECUTED.get(),
            ISOLATED_FAILURES.get(),
            CROSS_ISLAND_CONFLICTS.get());
    }

    /** Resets wave telemetry counters (intended for tests). */
    public static void resetStatsForTests() {
        WAVES_EXECUTED.set(0);
        ISLANDS_EXECUTED.set(0);
        UNITS_EXECUTED.set(0);
        ISOLATED_FAILURES.set(0);
        CROSS_ISLAND_CONFLICTS.set(0);
        SECTION_ESCAPE_CHUNKS.clear();
        heaviestBlockEntityIsland = null;
        heaviestBlockEntityUpdatedNanos = 0L;
        heaviestEntityIsland = null;
        heaviestEntityUpdatedNanos = 0L;
    }

    private static boolean isCheckerboardBoundedTopoKey(String topoKey) {
        return topoKey == null || topoKey.isEmpty()
            || topoKey.startsWith("spatial:")
            || topoKey.startsWith("create:belt:")
            || topoKey.startsWith("create:fluid_tank:")
            || topoKey.startsWith("create:item_vault:")
            || topoKey.startsWith("create_connected:item_silo:")
            || topoKey.startsWith("create:seat:")
            || topoKey.startsWith("create:super_glue:")
            || topoKey.startsWith("create:package:")
            || topoKey.startsWith("guardvillagers:guard:")
            || topoKey.startsWith("alexsmobs:entity:")
            || topoKey.startsWith("minecraft:mob:")
            || topoKey.startsWith("minecraft:vehicle:")
            || topoKey.startsWith("minecolonies:citizen-cell:");
    }

    /** Builds a radius-aware heterogeneous chunk conflict DAG plan when {@code island} is an
     * oversized, mutex-free spatial island whose majority of units stay within 1-chunk halos or
     * bounded Create multiblocks; minority oversized or non-bounded units run sequentially in {@code tailUnits}. */
    static ChunkDagPlan buildChunkDagPlan(String worldId, SuperIsland island) {
        if (island == null || island.processMutexKeys().length > 0 || island.units().isEmpty()) {
            return null;
        }
        ModDomain.Kind kind = island.units().get(0).domain();
        int minChunks = kind == ModDomain.Kind.ENTITY
            ? (island.units().size() >= 16 ? 2 : ENTITY_CHUNK_DAG_MIN_CHUNKS)
            : CHUNK_DAG_MIN_CHUNKS;
        int minUnits = kind == ModDomain.Kind.ENTITY ? ENTITY_CHUNK_DAG_MIN_UNITS : CHUNK_DAG_MIN_UNITS;
        boolean allowVerticalSectionSplit = kind == ModDomain.Kind.BLOCK_ENTITY
            && island.units().size() >= SECTION_SPLIT_MIN_UNITS;
        if (!allowVerticalSectionSplit
                && (island.footprintChunks().size() < minChunks || island.units().size() < minUnits)) {
            return null;
        }
        List<WorkUnit> units = island.units();
        boolean checkAdaptive = worldId != null && AdaptiveFootprintRegistry.hasWorld(worldId);
        Map<String, long[]> learned = checkAdaptive ? new HashMap<>(8) : null;
        LongOpenHashSet adaptiveScratch = checkAdaptive ? new LongOpenHashSet(4) : null;
        HashMap<String, int[]> localTopoBounds = null;
        Set<String> tailTopoKeys = null;
        for (int i = 0, n = units.size(); i < n; i++) {
            WorkUnit u = units.get(i);
            if ((u.tier() != ModDomain.Tier.L1_5_TOPOLOGY && u.tier() != ModDomain.Tier.L2_REGION)
                || u.initialChunks() == null || u.initialChunks().length == 0) {
                return null;
            }
            String topoKey = u.topologyKey();
            boolean hasTopoKey = topoKey != null && !topoKey.isEmpty();
            int halo = u.haloRadius();
            if (checkAdaptive) {
                String key = adaptiveKeyOf(u);
                if (key != null && !learned.containsKey(key)) {
                    adaptiveScratch.clear();
                    AdaptiveFootprintRegistry.copyInto(worldId, key, adaptiveScratch);
                    learned.put(key, adaptiveScratch.isEmpty() ? null : adaptiveScratch.toLongArray());
                }
            }
            if (!hasTopoKey) {
                if (halo > 2) {
                    return null;
                }
                continue;
            }
            if (tailTopoKeys != null && tailTopoKeys.contains(topoKey)) {
                continue;
            }
            boolean deferTopo = halo > 1 || !isCheckerboardBoundedTopoKey(topoKey);
            if (!deferTopo) {
                if (localTopoBounds == null) {
                    localTopoBounds = new HashMap<>(64);
                }
                long ownChunk = u.initialChunks()[0];
                int cx = ChunkPos.getX(ownChunk);
                int cz = ChunkPos.getZ(ownChunk);
                int[] b = localTopoBounds.get(topoKey);
                if (b == null) {
                    localTopoBounds.put(topoKey, new int[]{cx, cx, cz, cz});
                } else {
                    if (cx < b[0]) b[0] = cx;
                    if (cx > b[1]) b[1] = cx;
                    if (cz < b[2]) b[2] = cz;
                    if (cz > b[3]) b[3] = cz;
                    if (b[1] - b[0] > 2 || b[3] - b[2] > 2) {
                        deferTopo = true;
                        localTopoBounds.remove(topoKey);
                    }
                }
            }
            if (deferTopo) {
                if (tailTopoKeys == null) {
                    tailTopoKeys = new HashSet<>(8);
                }
                tailTopoKeys.add(topoKey);
            }
        }
        HashMap<String, Long> localTopoAnchor = null;
        if (localTopoBounds != null && !localTopoBounds.isEmpty()) {
            localTopoAnchor = new HashMap<>(localTopoBounds.size() * 2);
            for (var e : localTopoBounds.entrySet()) {
                if (tailTopoKeys != null && tailTopoKeys.contains(e.getKey())) {
                    continue;
                }
                int[] b = e.getValue();
                int anchorCx = Math.floorDiv(b[0] + b[1], 2);
                int anchorCz = Math.floorDiv(b[2] + b[3], 2);
                localTopoAnchor.put(e.getKey(), ChunkPos.asLong(anchorCx, anchorCz));
            }
        }
        var byChunk = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<ShardBucket>(
            island.footprintChunks().size());
        boolean hasMultiChunkBox = false;
        List<WorkUnit> tailUnits = null;
        LongOpenHashSet tailExtraSet = null;
        int mainCount = 0;
        for (int i = 0, n = units.size(); i < n; i++) {
            WorkUnit u = units.get(i);
            String topoKey = u.topologyKey();
            boolean hasTopoKey = topoKey != null && !topoKey.isEmpty();
            long[] extra = checkAdaptive ? learned.get(adaptiveKeyOf(u)) : null;
            if (u.haloRadius() > 1 || (hasTopoKey && tailTopoKeys != null && tailTopoKeys.contains(topoKey))) {
                if (extra != null) {
                    if (tailExtraSet == null) {
                        tailExtraSet = new LongOpenHashSet(extra.length);
                    }
                    for (long key : extra) {
                        tailExtraSet.add(key);
                    }
                }
                if (tailUnits == null) {
                    tailUnits = new ArrayList<>(8);
                }
                tailUnits.add(u);
                continue;
            }
            long assignChunk = (localTopoAnchor != null && hasTopoKey)
                ? localTopoAnchor.get(topoKey)
                : u.initialChunks()[0];
            ShardBucket bucket = byChunk.get(assignChunk);
            if (bucket == null) {
                bucket = new ShardBucket();
                byChunk.put(assignChunk, bucket);
            }
            bucket.units.add(u);
            int unitWriteRadius = (u.haloRadius() > 0 || hasTopoKey
                || (u.initialChunks() != null && u.initialChunks().length > 1)) ? 1 : 0;
            int acx = ChunkPos.getX(assignChunk);
            int acz = ChunkPos.getZ(assignChunk);
            int uMinCx = acx - unitWriteRadius;
            int uMaxCx = acx + unitWriteRadius;
            int uMinCz = acz - unitWriteRadius;
            int uMaxCz = acz + unitWriteRadius;
            if (localTopoBounds != null && hasTopoKey) {
                int[] tb = localTopoBounds.get(topoKey);
                if (tb != null && (tb[1] > tb[0] || tb[3] > tb[2])) {
                    int halo = Math.max(1, u.haloRadius());
                    uMinCx = Math.min(uMinCx, tb[0] - halo);
                    uMaxCx = Math.max(uMaxCx, tb[1] + halo);
                    uMinCz = Math.min(uMinCz, tb[2] - halo);
                    uMaxCz = Math.max(uMaxCz, tb[3] + halo);
                    hasMultiChunkBox = true;
                }
            }
            // A modded entity can span several chunks. Its declared halo applies to
            // every seed, including the far side of a bounding box or topology group.
            long[] seeds = u.initialChunks();
            int halo = Math.max(0, u.haloRadius());
            for (int j = 1; j < seeds.length; j++) {
                int x = ChunkPos.getX(seeds[j]);
                int z = ChunkPos.getZ(seeds[j]);
                uMinCx = Math.min(uMinCx, x - halo);
                uMaxCx = Math.max(uMaxCx, x + halo);
                uMinCz = Math.min(uMinCz, z - halo);
                uMaxCz = Math.max(uMaxCz, z + halo);
            }
            if (extra != null) {
                for (long key : extra) {
                    int x = ChunkPos.getX(key);
                    int z = ChunkPos.getZ(key);
                    uMinCx = Math.min(uMinCx, x);
                    uMaxCx = Math.max(uMaxCx, x);
                    uMinCz = Math.min(uMinCz, z);
                    uMaxCz = Math.max(uMaxCz, z);
                }
            }
            if (uMinCx < acx - unitWriteRadius || uMaxCx > acx + unitWriteRadius
                    || uMinCz < acz - unitWriteRadius || uMaxCz > acz + unitWriteRadius) {
                // Entity seed capture bounds each axis at 16 chunks plus the one-chunk halo.
                if ((long) uMaxCx - uMinCx > 17 || (long) uMaxCz - uMinCz > 17) {
                    return null;
                }
                hasMultiChunkBox = true;
            }
            bucket.minX = Math.min(bucket.minX, uMinCx);
            bucket.maxX = Math.max(bucket.maxX, uMaxCx);
            bucket.minZ = Math.min(bucket.minZ, uMinCz);
            bucket.maxZ = Math.max(bucket.maxZ, uMaxCz);
            int spanRadius = Math.max(unitWriteRadius,
                Math.max(Math.max(acx - uMinCx, uMaxCx - acx), Math.max(acz - uMinCz, uMaxCz - acz)));
            bucket.radius = Math.max(bucket.radius, spanRadius);
            mainCount++;
        }
        List<ShardBucket> finalBuckets = new ArrayList<>(byChunk.size());
        boolean any3DSplit = false;
        var chunkIt = byChunk.long2ObjectEntrySet().fastIterator();
        while (chunkIt.hasNext()) {
            var entry = chunkIt.next();
            long ck = entry.getLongKey();
            ShardBucket bucket = entry.getValue();
            bucket.chunkKey = ck;
            if (allowVerticalSectionSplit
                    && bucket.units.size() >= SECTION_SPLIT_MIN_UNITS
                    && !isSectionSplitDisabled(worldId, ck)) {
                List<WorkUnit> promotedTail = new ArrayList<>(4);
                List<ShardBucket> split3D = trySplitChunkBucket3D(ck, bucket, promotedTail);
                if (split3D != null) {
                    finalBuckets.addAll(split3D);
                    if (!promotedTail.isEmpty()) {
                        if (tailUnits == null) {
                            tailUnits = new ArrayList<>(promotedTail.size());
                        }
                        tailUnits.addAll(promotedTail);
                    }
                    any3DSplit = true;
                    continue;
                }
            }
            finalBuckets.add(bucket);
        }
        if (!any3DSplit && (mainCount < minUnits || byChunk.size() < minChunks)) {
            return null;
        }
        if (finalBuckets.size() < 2) {
            return null;
        }
        int shardCount = finalBuckets.size();
        WorkUnit[][] chunkShards = new WorkUnit[shardCount][];
        long[] chunkKeys = new long[shardCount];
        int[] shardRadii = new int[shardCount];
        boolean needBox = hasMultiChunkBox || any3DSplit;
        int[] boxMinCx = needBox ? new int[shardCount] : null;
        int[] boxMaxCx = needBox ? new int[shardCount] : null;
        int[] boxMinCz = needBox ? new int[shardCount] : null;
        int[] boxMaxCz = needBox ? new int[shardCount] : null;
        int[] boxMinSy = any3DSplit ? new int[shardCount] : null;
        int[] boxMaxSy = any3DSplit ? new int[shardCount] : null;
        int[] weights = new int[shardCount];
        for (int idx = 0; idx < shardCount; idx++) {
            ShardBucket bucket = finalBuckets.get(idx);
            chunkKeys[idx] = bucket.chunkKey;
            chunkShards[idx] = bucket.units.toArray(new WorkUnit[0]);
            shardRadii[idx] = bucket.radius;
            if (needBox) {
                boxMinCx[idx] = bucket.minX;
                boxMaxCx[idx] = bucket.maxX;
                boxMinCz[idx] = bucket.minZ;
                boxMaxCz[idx] = bucket.maxZ;
            }
            if (any3DSplit) {
                boxMinSy[idx] = bucket.minSy;
                boxMaxSy[idx] = bucket.maxSy;
            }
            weights[idx] = bucket.units.size();
        }
        FlatDagScheduler.Graph graph;
        if (any3DSplit) {
            graph = FlatDagScheduler.Graph.build3DBoundingBoxConflictGraph(
                boxMinCx, boxMaxCx, boxMinCz, boxMaxCz, boxMinSy, boxMaxSy, weights);
        } else if (hasMultiChunkBox) {
            graph = FlatDagScheduler.Graph.buildBoundingBoxConflictGraph(
                boxMinCx, boxMaxCx, boxMinCz, boxMaxCz, weights);
        } else {
            graph = FlatDagScheduler.Graph.buildHeterogeneousChunkNeighborhood(
                chunkKeys, weights, shardRadii);
        }
        if (graph.rootCount() < 2) {
            return null;
        }
        WorkUnit[] tailArr = tailUnits != null && !tailUnits.isEmpty() ? tailUnits.toArray(new WorkUnit[0]) : null;
        long[] tailExtraArr = tailExtraSet != null && !tailExtraSet.isEmpty() ? tailExtraSet.toLongArray() : null;
        return new ChunkDagPlan(chunkShards, chunkKeys, shardRadii,
            boxMinCx, boxMaxCx, boxMinCz, boxMaxCz, boxMinSy, boxMaxSy, graph, tailArr, tailExtraArr);
    }

    /** Conservative vertical section halo classification for BE 3D sub-splitting:
     * returns -1 for vertically unbounded actuators (routed to tailUnits), 0 for pure horizontal
     * single-block passive relays, and 1 for all other BEs (pipes, fans, chutes, belts, presses, etc.). */
    static int blockEntityVerticalHalo(WorkUnit unit) {
        String cg = unit.circuitGroup();
        if (cg == null || cg.isEmpty()) {
            return 1;
        }
        if (cg.contains("Gantry")
                || cg.contains("ElevatorPulley")
                || cg.contains("MechanicalPiston")
                || cg.contains("PistonExtensionPole")
                || cg.contains("RopePulley")
                || cg.contains("HosePulley")
                || cg.contains("BearingBlockEntity")
                || cg.contains("ContraptionControls")
                || cg.contains("ChainConveyorBlockEntity")
                || cg.contains("EncasedFanBlockEntity")
                || cg.contains("FluidTankBlockEntity")
                || cg.contains("ItemVaultBlockEntity")
                || cg.contains("ItemSiloBlockEntity")
                || cg.contains("ArmBlockEntity")
                || cg.contains("EjectorBlockEntity")
                || cg.contains("RedstoneLinkBlockEntity")
                || cg.contains("DisplayLinkBlockEntity")
                || cg.contains("DeployerBlockEntity")) {
            return -1;
        }
        if (cg.endsWith("SimpleKineticBlockEntity")
                || cg.endsWith("GearboxBlockEntity")
                || cg.endsWith("BracketedKineticBlockEntity")
                || cg.endsWith("SignBlockEntity")
                || cg.endsWith("HangingSignBlockEntity")) {
            return 0;
        }
        return 1;
    }

    /** Sub-splits a dense BE chunk bucket into vertical 3D section shards when at least two
     * resulting vertical section bands are disjoint along Y. */
    private static List<ShardBucket> trySplitChunkBucket3D(long chunkKey, ShardBucket parent,
                                                           List<WorkUnit> outTail) {
        List<WorkUnit> units = parent.units;
        int n = units.size();
        // Group topology-keyed multiblocks/belts so all units of one topology share one vertical band.
        Map<String, int[]> topoYBounds = null;
        Set<String> tailTopos = null;
        int minObservedSy = Integer.MAX_VALUE;
        int maxObservedSy = Integer.MIN_VALUE;
        for (int i = 0; i < n; i++) {
            WorkUnit u = units.get(i);
            int sy = u.sectionY();
            if (sy == WorkUnit.SECTION_Y_UNSET) {
                return null;
            }
            if (sy < minObservedSy) minObservedSy = sy;
            if (sy > maxObservedSy) maxObservedSy = sy;
            int yHalo = blockEntityVerticalHalo(u);
            String topo = u.topologyKey();
            if (topo != null && !topo.isEmpty()) {
                if (yHalo < 0) {
                    if (tailTopos == null) tailTopos = new HashSet<>(4);
                    tailTopos.add(topo);
                    continue;
                }
                if (topoYBounds == null) topoYBounds = new HashMap<>(16);
                int[] yb = topoYBounds.get(topo);
                if (yb == null) {
                    topoYBounds.put(topo, new int[]{sy, sy, yHalo});
                } else {
                    if (sy < yb[0]) yb[0] = sy;
                    if (sy > yb[1]) yb[1] = sy;
                    if (yHalo > yb[2]) yb[2] = yHalo;
                }
            }
        }
        if (maxObservedSy - minObservedSy < 1) {
            return null;
        }
        var bySection = new it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap<ShardBucket>(8);
        List<WorkUnit> localTail = null;
        for (int i = 0; i < n; i++) {
            WorkUnit u = units.get(i);
            int yHalo = blockEntityVerticalHalo(u);
            String topo = u.topologyKey();
            boolean hasTopo = topo != null && !topo.isEmpty();
            if (yHalo < 0 || (hasTopo && tailTopos != null && tailTopos.contains(topo))) {
                if (localTail == null) localTail = new ArrayList<>(4);
                localTail.add(u);
                continue;
            }
            int sy = u.sectionY();
            int anchorSy = sy;
            int uMinSy = sy - yHalo;
            int uMaxSy = sy + yHalo;
            if (hasTopo && topoYBounds != null) {
                int[] yb = topoYBounds.get(topo);
                if (yb != null) {
                    anchorSy = (yb[0] + yb[1]) >> 1;
                    uMinSy = yb[0] - yb[2];
                    uMaxSy = yb[1] + yb[2];
                }
            }
            ShardBucket sb = bySection.get(anchorSy);
            if (sb == null) {
                sb = new ShardBucket();
                sb.chunkKey = chunkKey;
                sb.minX = parent.minX;
                sb.maxX = parent.maxX;
                sb.minZ = parent.minZ;
                sb.maxZ = parent.maxZ;
                sb.radius = parent.radius;
                sb.minSy = uMinSy;
                sb.maxSy = uMaxSy;
                bySection.put(anchorSy, sb);
            } else {
                if (uMinSy < sb.minSy) sb.minSy = uMinSy;
                if (uMaxSy > sb.maxSy) sb.maxSy = uMaxSy;
            }
            sb.units.add(u);
        }
        if (bySection.size() < 2) {
            return null;
        }
        // Only split when at least one pair of section buckets is vertically disjoint.
        List<ShardBucket> result = new ArrayList<>(bySection.size());
        result.addAll(bySection.values());
        boolean hasDisjointPair = false;
        for (int i = 0, m = result.size(); i < m && !hasDisjointPair; i++) {
            ShardBucket a = result.get(i);
            for (int j = i + 1; j < m; j++) {
                ShardBucket b = result.get(j);
                if (a.maxSy < b.minSy || b.maxSy < a.minSy) {
                    hasDisjointPair = true;
                    break;
                }
            }
        }
        if (!hasDisjointPair) {
            return null;
        }
        if (localTail != null && !localTail.isEmpty()) {
            outTail.addAll(localTail);
        }
        return result;
    }

    private static void executeIslandOnWorker(String worldId, SuperIsland island, ModWaveScope scope) {
        executeIslandOnWorker(worldId, island, scope, null, null, -1);
    }

    private static void executeIslandOnWorker(String worldId, SuperIsland island, ModWaveScope scope,
                                              ChunkDagPlan plan, PreparedWave prepared, int islandIdx) {
        if (plan != null) {
            WorkerPool pool = SharedRuntime.shared().pool();
            if (pool != null && pool.accepting() && pool.count() >= 2) {
                executeChunkDagIsland(pool, worldId, island, scope, plan, prepared, islandIdx);
                return;
            }
        }
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        String leaseDomain = island.primaryTier() == ModDomain.Tier.L1_5_TOPOLOGY
            ? "mod-topo:" + island.primaryFootprintKey()
            : "mod-lane:" + island.primaryCircuitGroup();
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease(leaseDomain);
        ModWaveScope prevScope = ModWaveScope.enter(scope);
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        int localExecuted = 0;
        try {
            List<WorkUnit> units = island.units();
            if (units.size() >= 8 && units.get(0).domain() == ModDomain.Kind.ENTITY) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityClusterSensorForkJoin
                    .preforkWorkUnitBatch(worldId, units);
            }
            for (int i = 0, n = units.size(); i < n; i++) {
                WorkUnit u = units.get(i);
                scope.setActiveUnit(u);
                try {
                    u.action().run();
                    scope.markUnitCommitted();
                    localExecuted++;
                } catch (Throwable fault) {
                    if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                            .unwrapColdChunkPending(fault) != null) {
                        scope.rollbackUncommittedDeferredActions();
                        continue;
                    }
                    if (ModWaveScope.unwrapCrossIslandWrite(fault) != null) {
                        scope.rollbackUncommittedDeferredActions();
                        CROSS_ISLAND_CONFLICTS.incrementAndGet();
                        ISOLATED_FAILURES.incrementAndGet();
                        continue;
                    }
                    scope.rollbackUncommittedDeferredActions();
                    ISOLATED_FAILURES.incrementAndGet();
                    ModCircuitBreaker.recordFailure(u.circuitGroup(), u.domain(), u.tier(), fault);
                }
            }
        } finally {
            scope.setActiveUnit(null);
            scope.setActiveFootprintKey(null);
            scope.setActiveCircuitGroup(null);
            io.izzel.arclight.common.mod.util.ArclightCaptures.resetCurrentWorkerFrame();
            if (localExecuted > 0) {
                UNITS_EXECUTED.addAndGet(localExecuted);
            }
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
            }
            ModWaveScope.exit(prevScope);
            OwnerUnitPermit.exit();
        }
    }

    private static void executeChunkDagIsland(WorkerPool pool, String worldId, SuperIsland island,
                                              ModWaveScope parentScope, ChunkDagPlan plan,
                                              PreparedWave prepared, int islandIdx) {
        String leaseDomain = "mod-topo:" + island.primaryFootprintKey();
        WorkUnit[][] shards = plan.chunkShards;
        long[] chunkKeys = plan.chunkKeys;
        int shardCount = shards.length;
        ModWaveScope[] childScopes = new ModWaveScope[shardCount];
        for (int i = 0; i < shardCount; i++) {
            childScopes[i] = plan.forkScope(parentScope, i);
        }
        int helpers = Math.min(shardCount, Math.max(1, pool.count() - 1));
        FlatDagScheduler.Execution exec = FlatDagScheduler.launchAsync(
            pool,
            plan.graph,
            nodeId -> runUnitArrayWithScope(worldId, leaseDomain, shards[nodeId], childScopes[nodeId]),
            null,
            helpers);
        if (prepared != null) {
            prepared.setChunkDagStealer(islandIdx, exec::tryStealOne);
        }
        try {
            exec.participateAndAwait(false);
        } finally {
            if (prepared != null) {
                prepared.setChunkDagStealer(islandIdx, null);
            }
        }
        for (int i = 0; i < shardCount; i++) {
            parentScope.mergeSubShard(childScopes[i]);
        }
        if (plan.tailUnits != null && plan.tailUnits.length > 0) {
            parentScope.markUnitCommitted();
            runUnitArrayWithScope(worldId, leaseDomain, plan.tailUnits, parentScope);
        }
    }

    private static void runUnitArrayWithScope(String worldId, String leaseDomain,
                                              WorkUnit[] units, ModWaveScope scope) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease(leaseDomain);
        ModWaveScope prevScope = ModWaveScope.enter(scope);
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        int localExecuted = 0;
        try {
            if (units.length >= 8 && units[0].domain() == ModDomain.Kind.ENTITY) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityClusterSensorForkJoin
                    .preforkWorkUnitArray(worldId, units);
            }
            for (int i = 0; i < units.length; i++) {
                WorkUnit u = units[i];
                scope.setActiveUnit(u);
                try {
                    u.action().run();
                    scope.markUnitCommitted();
                    localExecuted++;
                } catch (Throwable fault) {
                    if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                            .unwrapColdChunkPending(fault) != null) {
                        scope.rollbackUncommittedDeferredActions();
                        continue;
                    }
                    if (ModWaveScope.unwrapCrossIslandWrite(fault) != null) {
                        scope.rollbackUncommittedDeferredActions();
                        CROSS_ISLAND_CONFLICTS.incrementAndGet();
                        ISOLATED_FAILURES.incrementAndGet();
                        continue;
                    }
                    scope.rollbackUncommittedDeferredActions();
                    ISOLATED_FAILURES.incrementAndGet();
                    ModCircuitBreaker.recordFailure(u.circuitGroup(), u.domain(), u.tier(), fault);
                }
            }
        } finally {
            scope.setActiveUnit(null);
            scope.setActiveFootprintKey(null);
            scope.setActiveCircuitGroup(null);
            io.izzel.arclight.common.mod.util.ArclightCaptures.resetCurrentWorkerFrame();
            if (localExecuted > 0) {
                UNITS_EXECUTED.addAndGet(localExecuted);
            }
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
            }
            ModWaveScope.exit(prevScope);
            OwnerUnitPermit.exit();
        }
    }

    static String adaptiveKeyOf(WorkUnit u) {
        if (u == null) {
            return null;
        }
        String key = u.adaptiveKey();
        return (!key.isEmpty() && !key.equals(u.circuitGroup())) ? key : null;
    }

    private static void runInlineOrdered(List<WorkUnit> units) {
        int localExecuted = 0;
        try {
            for (int i = 0, n = units.size(); i < n; i++) {
                WorkUnit u = units.get(i);
                try {
                    u.action().run();
                    localExecuted++;
                } catch (Throwable fault) {
                    if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                            .unwrapColdChunkPending(fault) != null) {
                        continue;
                    }
                    if (ModWaveScope.unwrapCrossIslandWrite(fault) != null) {
                        CROSS_ISLAND_CONFLICTS.incrementAndGet();
                        ISOLATED_FAILURES.incrementAndGet();
                        break;
                    }
                    ISOLATED_FAILURES.incrementAndGet();
                    ModCircuitBreaker.recordFailure(u.circuitGroup(), u.domain(), u.tier(), fault);
                }
            }
        } finally {
            if (localExecuted > 0) {
                UNITS_EXECUTED.addAndGet(localExecuted);
            }
        }
    }

    /** Executes one pre-partitioned chunk-DAG shard on the current thread under {@code shardScope}. */
    public static void executeChunkDagShardOnCurrentThread(String worldId, PreparedWave prepared,
                                                           int islandIdx, int shardIdx,
                                                           ModWaveScope shardScope) {
        if (prepared == null || shardScope == null) {
            return;
        }
        ChunkDagPlan plan = prepared.chunkDagPlan(islandIdx);
        if (plan == null || shardIdx < 0 || shardIdx >= plan.chunkShards.length) {
            return;
        }
        String leaseDomain = "mod-topo:" + prepared.islands[islandIdx].primaryFootprintKey();
        runUnitArrayWithScope(worldId, leaseDomain, plan.chunkShards[shardIdx], shardScope);
    }

    /** Executes the post-DAG tail units of a chunk-DAG island on the current thread under {@code parentScope}. */
    public static void executeChunkDagTailOnCurrentThread(String worldId, PreparedWave prepared,
                                                          int islandIdx, ModWaveScope parentScope) {
        if (prepared == null || parentScope == null) {
            return;
        }
        ChunkDagPlan plan = prepared.chunkDagPlan(islandIdx);
        if (plan == null || plan.tailUnits == null || plan.tailUnits.length == 0) {
            return;
        }
        String leaseDomain = "mod-topo:" + prepared.islands[islandIdx].primaryFootprintKey();
        runUnitArrayWithScope(worldId, leaseDomain, plan.tailUnits, parentScope);
    }

    /** Executes one super-island under its bound ModWaveScope on the calling thread (worker or host). */
    public static void executeIslandOnCurrentThread(String worldId, SuperIsland island, ModWaveScope scope) {
        executeIslandOnWorker(worldId, island, scope, null, null, -1);
    }

    /** Executes one super-island from {@code prepared} under its bound ModWaveScope, fanning out
     * via its precomputed chunk-neighborhood DAG plan when eligible. */
    public static void executePreparedIslandOnCurrentThread(String worldId, PreparedWave prepared,
                                                            int islandIdx, ModWaveScope scope) {
        SuperIsland island = prepared.islands[islandIdx];
        executeIslandOnWorker(worldId, island, scope, prepared.chunkDagPlan(islandIdx),
            prepared, islandIdx);
    }
}
