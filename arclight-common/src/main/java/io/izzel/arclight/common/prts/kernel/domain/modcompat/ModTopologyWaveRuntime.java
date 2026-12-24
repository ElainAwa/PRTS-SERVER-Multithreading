/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/** Universal dual-key union-find wave runtime shared by phase B (block entities, scheduled ticks,
 * random ticks, modded entities) and phase C (central EventBus loops such as MineColonies and AE2).
 * Units sharing either a TopologyKey or any Adaptive ChunkFootprint chunk merge into one ordered
 * super-island, while disjoint super-islands execute concurrently on the shared {@link WorkerPool}
 * under process-wide {@link ModLaneCoordinator} exclusion and {@link ModWaveScope} write guards. */
public final class ModTopologyWaveRuntime {

    /** One third-party schedulable unit submitted to a phase B/C compatibility wave. */
    public record WorkUnit(String worldId, String circuitGroup, ModDomain.Kind domain,
                           ModDomain.Tier tier, String topologyKey, String processMutexKey,
                           long[] initialChunks, int haloRadius, Runnable action) {
    }

    /** Merged super-island of causally or spatially coupled work units. */
    public record SuperIsland(int islandId, List<WorkUnit> units, String[] processMutexKeys,
                              LongOpenHashSet footprintChunks, String primaryFootprintKey,
                              String primaryCircuitGroup, ModDomain.Tier primaryTier) {
    }

    /** Read-only wave telemetry snapshot for diagnostics and verification. */
    public record Stats(long wavesExecuted, long islandsExecuted, long unitsExecuted,
                        long isolatedFailures, long crossIslandConflicts) {
    }

    /** Snapshot of the heaviest island observed in a multi-island wave for operator diagnostics. */
    public record HeaviestIsland(String worldId, ModDomain.Kind domain, String label,
                                 int units, int chunks, int centerBlockX, int centerBlockZ,
                                 long emaNanos, long waveTotalNanos, int waveIslands) {
    }

    private static final int CHECKERBOARD_COLORS = 9;
    private static final int CHECKERBOARD_MIN_CHUNKS = 7;
    private static final int CHECKERBOARD_MIN_UNITS = 32;

    /** Precomputed 3x3 (9-color) checkerboard shard plan for oversized radius-0 percolation islands.
     * Any two chunks of the same color satisfy |dx| >= 3 or |dz| >= 3, so even their 3x3 neighbor
     * halos (and underlying PalettedContainer sections) are strictly disjoint. */
    static final class CheckerboardPlan {
        final WorkUnit[][][] colorShards;
        final long[][] colorChunkKeys;
        final WorkUnit[] tailUnits;
        final int nonEmptyColors;
        final int maxColorShards;

        CheckerboardPlan(WorkUnit[][][] colorShards, long[][] colorChunkKeys,
                         WorkUnit[] tailUnits, int nonEmptyColors, int maxColorShards) {
            this.colorShards = colorShards;
            this.colorChunkKeys = colorChunkKeys;
            this.tailUnits = tailUnits;
            this.nonEmptyColors = nonEmptyColors;
            this.maxColorShards = maxColorShards;
        }
    }

    /** Pre-partitioned, cost-adaptive LPT wave plan reusable across steady-state ticks with zero
     * per-tick union-find or footprint rebuilding. */
    public static final class PreparedWave {
        private final String worldId;
        private final SuperIsland[] islands;
        private final Long2IntOpenHashMap declaredOwner;
        private final boolean allMutexFree;
        private final int totalUnits;
        private final long[] islandCostNanos;
        private final int[] dispatchOrder;
        private final CheckerboardPlan[] checkerboardPlans;
        private int waveRuns;

        PreparedWave(String worldId, SuperIsland[] islands, Long2IntOpenHashMap declaredOwner,
                     boolean allMutexFree, int totalUnits) {
            this.worldId = worldId;
            this.islands = islands;
            this.declaredOwner = declaredOwner;
            this.allMutexFree = allMutexFree;
            this.totalUnits = totalUnits;
            int n = islands.length;
            this.islandCostNanos = new long[n];
            this.dispatchOrder = new int[n];
            CheckerboardPlan[] plans = null;
            for (int i = 0; i < n; i++) {
                this.dispatchOrder[i] = i;
                CheckerboardPlan plan = buildCheckerboardPlan(worldId, islands[i]);
                if (plan != null) {
                    if (plans == null) {
                        plans = new CheckerboardPlan[n];
                    }
                    plans[i] = plan;
                }
            }
            this.checkerboardPlans = plans;
        }

        CheckerboardPlan checkerboardPlan(int islandIdx) {
            return checkerboardPlans != null && islandIdx >= 0 && islandIdx < checkerboardPlans.length
                ? checkerboardPlans[islandIdx] : null;
        }

        public int islandCount() {
            return islands.length;
        }

        public int totalUnits() {
            return totalUnits;
        }

        /** Returns true when {@code chunkKey} is declared by any island in this prepared wave. */
        public boolean ownsChunk(long chunkKey) {
            return ownerIslandOf(chunkKey) >= 0;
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

        /** Returns the island index owning {@code chunkKey}, or -1 when unclaimed. */
        public int ownerIslandOf(long chunkKey) {
            if (declaredOwner != null) {
                return declaredOwner.get(chunkKey);
            }
            return islands.length == 1 && islands[0].footprintChunks().contains(chunkKey) ? 0 : -1;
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
            return dispatchOrder;
        }

        public void recordIslandCostExternal(int islandIdx, long elapsedNanos) {
            recordIslandCost(islandIdx, elapsedNanos);
        }

        public void refreshOrderExternal(String resolvedWorld, ModDomain.Kind domain) {
            refreshOrderAndSnapshot(resolvedWorld, domain);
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
            if (n < 2) {
                return;
            }
            int run = ++waveRuns;
            if (run != 1 && (run & 15) != 0) {
                return;
            }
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
                dispatchOrder[j + 1] = keyIdx;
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
                islandCostNanos[topIdx], totalNanos, n);
            if (domain == ModDomain.Kind.BLOCK_ENTITY) {
                heaviestBlockEntityIsland = snap;
            } else if (domain == ModDomain.Kind.ENTITY) {
                heaviestEntityIsland = snap;
            }
        }
    }

    private static final class PartitionScratch {
        int[] parent = new int[256];
        int[] rootToIsland = new int[256];
        final HashMap<String, Integer> topoToFirst = new HashMap<>(256);
        final Long2IntOpenHashMap chunkToFirst = new Long2IntOpenHashMap(1024);
        final Long2IntOpenHashMap seedExpandedRadius = new Long2IntOpenHashMap(512);
        final LongOpenHashSet adaptiveScratch = new LongOpenHashSet(16);

        PartitionScratch() {
            chunkToFirst.defaultReturnValue(-1);
            seedExpandedRadius.defaultReturnValue(-1);
        }

        void prepare(int n) {
            if (parent.length < n) {
                int next = Math.max(n, parent.length * 2);
                parent = new int[next];
                rootToIsland = new int[next];
            }
            for (int i = 0; i < n; i++) {
                parent[i] = i;
                rootToIsland[i] = -1;
            }
            topoToFirst.clear();
            chunkToFirst.clear();
            seedExpandedRadius.clear();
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

    private static final ThreadLocal<PartitionScratch> PARTITION_SCRATCH =
        ThreadLocal.withInitial(PartitionScratch::new);
    private static final Comparator<SuperIsland> LARGEST_FIRST =
        (a, b) -> Integer.compare(b.units().size(), a.units().size());

    private static final AtomicLong WAVES_EXECUTED = new AtomicLong();
    private static final AtomicLong ISLANDS_EXECUTED = new AtomicLong();
    private static final AtomicLong UNITS_EXECUTED = new AtomicLong();
    private static final AtomicLong ISOLATED_FAILURES = new AtomicLong();
    private static final AtomicLong CROSS_ISLAND_CONFLICTS = new AtomicLong();
    private static volatile HeaviestIsland heaviestBlockEntityIsland;
    private static volatile HeaviestIsland heaviestEntityIsland;
    private static volatile java.util.function.BooleanSupplier cooperativePump;
    private static volatile Runnable waveDeferralEnter;
    private static volatile Runnable waveDeferralExit;

    private ModTopologyWaveRuntime() {
    }

    /** Services one iteration of the host cooperative pump if installed. */
    public static void pumpCooperativeHostOnce() {
        java.util.function.BooleanSupplier pump = cooperativePump;
        if (pump != null) {
            pump.getAsBoolean();
        }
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

    /** Installs the host/worker cooperative read-demand and event-dispatch pump callback. */
    public static void installCooperativePump(java.util.function.BooleanSupplier pump) {
        cooperativePump = pump;
    }

    /** Installs optional wave-level chunk lifecycle deferral hooks invoked around parallel dispatch. */
    public static void installWaveDeferralHooks(Runnable enter, Runnable exit) {
        waveDeferralEnter = enter;
        waveDeferralExit = exit;
    }

    /** Partitions {@code units} into disjoint {@link SuperIsland}s in O(N) using a dual-key
     * union-find over {@code topologyKey} and expanded {@code Adaptive ChunkFootprint}. */
    public static List<SuperIsland> partitionUnits(List<WorkUnit> units) {
        int n = units == null ? 0 : units.size();
        if (n == 0) {
            return List.of();
        }
        PartitionScratch scratch = PARTITION_SCRATCH.get();
        scratch.prepare(n);
        int[] parent = scratch.parent;
        int[] rootToIsland = scratch.rootToIsland;
        HashMap<String, Integer> topoToFirst = scratch.topoToFirst;
        Long2IntOpenHashMap chunkToFirst = scratch.chunkToFirst;
        Long2IntOpenHashMap seedExpandedRadius = scratch.seedExpandedRadius;
        LongOpenHashSet adaptiveScratch = scratch.adaptiveScratch;

        String lastAdaptiveWorld = null;
        boolean lastAdaptivePresent = false;

        for (int i = 0; i < n; i++) {
            WorkUnit u = units.get(i);
            String topo = u.topologyKey();
            if (topo != null && !topo.isEmpty()) {
                Integer prev = topoToFirst.putIfAbsent(topo, i);
                if (prev != null) {
                    union(parent, prev, i);
                }
            }
            long[] seeds = u.initialChunks();
            int radius = Math.max(0, Math.min(2, u.haloRadius()));
            if (seeds != null) {
                for (long ck : seeds) {
                    int prevRadius = seedExpandedRadius.get(ck);
                    if (prevRadius >= radius) {
                        int prev = chunkToFirst.get(ck);
                        if (prev >= 0) {
                            union(parent, prev, i);
                        }
                    } else {
                        seedExpandedRadius.put(ck, radius);
                        if (radius == 0) {
                            int prev = chunkToFirst.putIfAbsent(ck, i);
                            if (prev >= 0) {
                                union(parent, prev, i);
                            }
                        } else {
                            int cx = ChunkPos.getX(ck);
                            int cz = ChunkPos.getZ(ck);
                            for (int dx = -radius; dx <= radius; dx++) {
                                for (int dz = -radius; dz <= radius; dz++) {
                                    long nck = ChunkPos.asLong(cx + dx, cz + dz);
                                    int prev = chunkToFirst.putIfAbsent(nck, i);
                                    if (prev >= 0) {
                                        union(parent, prev, i);
                                    }
                                }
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
                if (lastAdaptivePresent) {
                    String fpKey = topo != null && !topo.isEmpty() ? topo : u.circuitGroup();
                    adaptiveScratch.clear();
                    AdaptiveFootprintRegistry.copyInto(uWorld, fpKey, adaptiveScratch);
                    if (!adaptiveScratch.isEmpty()) {
                        var it = adaptiveScratch.iterator();
                        while (it.hasNext()) {
                            long ck = it.nextLong();
                            int prev = chunkToFirst.putIfAbsent(ck, i);
                            if (prev >= 0) {
                                union(parent, prev, i);
                            }
                        }
                    }
                }
            }
        }

        List<List<WorkUnit>> islandUnits = new ArrayList<>();
        List<LongOpenHashSet> islandFootprints = new ArrayList<>();
        List<Set<String>> islandMutexes = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            int idx = rootToIsland[root];
            if (idx < 0) {
                idx = islandUnits.size();
                rootToIsland[root] = idx;
                islandUnits.add(new ArrayList<>(8));
                islandFootprints.add(new LongOpenHashSet(16));
                islandMutexes.add(null);
            }
            WorkUnit u = units.get(i);
            islandUnits.get(idx).add(u);
            String mutex = u.processMutexKey();
            if (mutex != null && !mutex.isEmpty()) {
                Set<String> set = islandMutexes.get(idx);
                if (set == null) {
                    set = new LinkedHashSet<>(2);
                    islandMutexes.set(idx, set);
                }
                set.add(mutex);
            }
        }

        var chunkIt = chunkToFirst.long2IntEntrySet().fastIterator();
        while (chunkIt.hasNext()) {
            var entry = chunkIt.next();
            int islandIdx = rootToIsland[find(parent, entry.getIntValue())];
            islandFootprints.get(islandIdx).add(entry.getLongKey());
        }

        List<SuperIsland> result = new ArrayList<>(islandUnits.size());
        String[] emptyMutex = new String[0];
        for (int i = 0; i < islandUnits.size(); i++) {
            List<WorkUnit> group = islandUnits.get(i);
            WorkUnit head = group.get(0);
            String fpKey = head.topologyKey() != null && !head.topologyKey().isEmpty()
                ? head.topologyKey() : head.circuitGroup();
            Set<String> mset = islandMutexes.get(i);
            String[] mutexes = mset == null ? emptyMutex : mset.toArray(new String[0]);
            result.add(new SuperIsland(i, group, mutexes, islandFootprints.get(i),
                fpKey, head.circuitGroup(), head.tier()));
        }
        return result;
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
        int totalChunks = 0;
        boolean allMutexFree = true;
        for (int i = 0; i < islandCount; i++) {
            SuperIsland isl = ordered[i];
            if (isl.islandId() != i) {
                ordered[i] = new SuperIsland(i, isl.units(), isl.processMutexKeys(),
                    isl.footprintChunks(), isl.primaryFootprintKey(),
                    isl.primaryCircuitGroup(), isl.primaryTier());
            }
            totalChunks += ordered[i].footprintChunks().size();
            if (ordered[i].processMutexKeys().length > 0) {
                allMutexFree = false;
            }
        }
        Long2IntOpenHashMap declaredOwner = null;
        if (islandCount > 1) {
            declaredOwner = new Long2IntOpenHashMap(Math.max(16, totalChunks));
            declaredOwner.defaultReturnValue(-1);
            for (int i = 0; i < islandCount; i++) {
                var it = ordered[i].footprintChunks().iterator();
                while (it.hasNext()) {
                    declaredOwner.put(it.nextLong(), i);
                }
            }
        }
        String resolvedWorld = worldId != null ? worldId : units.get(0).worldId();
        return new PreparedWave(resolvedWorld, ordered, declaredOwner, allMutexFree, units.size());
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
            List<WorkUnit> deferredLane = new ArrayList<>(laneUnits.size());
            boundedWave = mergeNonBridgingLaneUnits(boundedWave, laneUnits, deferredLane);
            runPreparedWaveOnPool(pool, level, domain, boundedWave);
            if (!deferredLane.isEmpty()) {
                runHomogeneousWaveOnPool(pool, level, domain, deferredLane);
            }
            return;
        }
        runHomogeneousWaveOnPool(pool, level, domain, units);
    }

    private static final int MAX_MUTEX_MERGE_ISLAND_UNITS = 64;
    private static final long INITIAL_WAIT_PARK_NANOS = 10_000L;
    private static final long MAX_WAIT_PARK_NANOS = 250_000L;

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
                    String topo = u.topologyKey();
                    String fpKey = topo != null && !topo.isEmpty() ? topo : u.circuitGroup();
                    adaptiveScratch.clear();
                    AdaptiveFootprintRegistry.copyInto(boundedWave.worldId, fpKey, adaptiveScratch);
                    if (!adaptiveScratch.isEmpty()) {
                        var it = adaptiveScratch.iterator();
                        while (it.hasNext()) {
                            long ck = it.nextLong();
                            groupChunks.add(ck);
                            int hit = mergedChunkOwner(boundedWave, claimedOwner, ck);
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
        int totalChunks = 0;
        for (int i = 0; i < arr.length; i++) {
            SuperIsland isl = arr[i];
            if (isl.islandId() != i) {
                arr[i] = new SuperIsland(i, isl.units(), isl.processMutexKeys(),
                    isl.footprintChunks(), isl.primaryFootprintKey(),
                    isl.primaryCircuitGroup(), isl.primaryTier());
            }
            totalChunks += arr[i].footprintChunks().size();
        }
        Long2IntOpenHashMap declaredOwner = arr.length > 1 ? new Long2IntOpenHashMap(Math.max(16, totalChunks)) : null;
        if (declaredOwner != null) {
            declaredOwner.defaultReturnValue(-1);
            for (int i = 0; i < arr.length; i++) {
                var it = arr[i].footprintChunks().iterator();
                while (it.hasNext()) {
                    declaredOwner.put(it.nextLong(), i);
                }
            }
        }
        return new PreparedWave(boundedWave.worldId, arr, declaredOwner, allMutexFree,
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
        if (b >= 0) {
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
        if (b >= 0) {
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

    /** Live asynchronous wave handle enabling overlapping waves, host tail-stealing, and region DAGs. */
    public static final class ActiveWave {
        private final ServerLevel level;
        private final String worldId;
        private final ModDomain.Kind domain;
        private final PreparedWave prepared;
        private final SuperIsland[] islands;
        private final int[] freeOrder;
        private final ModWaveScope[] scopes;
        private final AtomicLong freeDeque;
        private final AtomicInteger remaining;
        private final CompletableFuture<Void> waveDone;
        private final List<SuperIsland> rejected;
        private final Runnable deferExit;
        private final boolean deferEntered;
        private boolean finished;

        ActiveWave(ServerLevel level, String worldId, ModDomain.Kind domain, PreparedWave prepared,
                   SuperIsland[] islands, int[] freeOrder, ModWaveScope[] scopes, AtomicLong freeDeque,
                   AtomicInteger remaining, CompletableFuture<Void> waveDone, List<SuperIsland> rejected,
                   Runnable deferExit, boolean deferEntered) {
            this.level = level;
            this.worldId = worldId;
            this.domain = domain;
            this.prepared = prepared;
            this.islands = islands;
            this.freeOrder = freeOrder;
            this.scopes = scopes;
            this.freeDeque = freeDeque;
            this.remaining = remaining;
            this.waveDone = waveDone;
            this.rejected = rejected;
            this.deferExit = deferExit;
            this.deferEntered = deferEntered;
        }

        public boolean isDone() {
            return waveDone.isDone();
        }

        public CompletableFuture<Void> future() {
            return waveDone;
        }

        /** Steals at most one lightest mutex-free island from the tail on the calling host thread. */
        public boolean tryStealTailOnHost() {
            if (freeDeque == null || freeOrder == null || waveDone.isDone()) {
                return false;
            }
            int slot = claimTail(freeDeque);
            if (slot < 0) {
                return false;
            }
            int idx = freeOrder[slot];
            long t0 = System.nanoTime();
            try {
                executeIslandOnWorker(worldId, islands[idx], scopes[idx], prepared.checkerboardPlan(idx));
            } finally {
                prepared.recordIslandCost(idx, System.nanoTime() - t0);
                if (remaining.decrementAndGet() == 0) {
                    waveDone.complete(null);
                }
            }
            return true;
        }

        /** Awaits completion cooperatively (tail-stealing while work remains), flushes scopes, and runs rejected islands. */
        public void awaitAndFinishOnHost() {
            if (finished) {
                return;
            }
            finished = true;
            try {
                if (!waveDone.isDone()) {
                    awaitWaveCooperatively(waveDone, this::tryStealTailOnHost);
                }
                prepared.refreshOrderAndSnapshot(worldId, domain);
                int islandCount = islands.length;
                int comparatorIslands = 0;
                for (int i = 0; i < islandCount; i++) {
                    if (scopes[i].hasDeferredComparators()) {
                        comparatorIslands++;
                    }
                }
                LongOpenHashSet waveComparatorDedupe = comparatorIslands > 1 ? new LongOpenHashSet(16) : null;
                for (int i = 0; i < islandCount; i++) {
                    scopes[i].flushOnHost(waveComparatorDedupe);
                }
            } finally {
                if (deferEntered && deferExit != null) {
                    deferExit.run();
                }
            }
            if (rejected != null) {
                for (SuperIsland island : rejected) {
                    runInlineOrdered(island.units());
                }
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

    /** Launches a pre-partitioned {@link PreparedWave} asynchronously on {@code pool}, returning a
     * handle for concurrent overlap and host tail-stealing, or {@code null} when inline fallback is required. */
    public static ActiveWave launchPreparedWaveAsync(WorkerPool pool, ServerLevel level,
                                                     ModDomain.Kind domain, PreparedWave prepared,
                                                     boolean manageDeferral) {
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
            scopes[i] = new ModWaveScope(level, worldId, i, island.primaryFootprintKey(),
                island.primaryCircuitGroup(), domain, island.primaryTier(),
                gameTime, island.footprintChunks(), claimBoard);
        }

        WAVES_EXECUTED.incrementAndGet();
        ISLANDS_EXECUTED.addAndGet(islandCount);
        AtomicInteger remaining = new AtomicInteger(islandCount);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        List<SuperIsland> rejected = null;
        Runnable deferEnter = manageDeferral ? waveDeferralEnter : null;
        Runnable deferExit = manageDeferral ? waveDeferralExit : null;
        boolean deferEntered = false;
        if (deferEnter != null) {
            deferEnter.run();
            deferEntered = true;
        }
        int[] freeOrder = null;
        AtomicLong freeDeque = null;
        try {
            if (prepared.allMutexFree) {
                freeOrder = order;
                freeDeque = new AtomicLong(islandCount & 0xFFFFFFFFL);
                final AtomicLong dequeRef = freeDeque;
                int workerCount = Math.min(islandCount, pool.count());
                int submitted = pool.submitGenericFanout(workerCount, ignored -> {
                    int slot;
                    while ((slot = claimHead(dequeRef)) >= 0) {
                        int idx = order[slot];
                        long t0 = System.nanoTime();
                        try {
                            executeIslandOnWorker(worldId, islands[idx], scopes[idx],
                                prepared.checkerboardPlan(idx));
                        } finally {
                            prepared.recordIslandCost(idx, System.nanoTime() - t0);
                            if (remaining.decrementAndGet() == 0) {
                                waveDone.complete(null);
                            }
                        }
                    }
                }, NO_CANCEL);
                if (submitted == 0) {
                    int slot;
                    while ((slot = claimHead(dequeRef)) >= 0) {
                        int idx = order[slot];
                        runInlineOrdered(islands[idx].units());
                        if (remaining.decrementAndGet() == 0) {
                            waveDone.complete(null);
                        }
                    }
                }
            } else {
                int[] freeIndices = new int[islandCount];
                int freeCount = 0;
                for (int slot = 0; slot < islandCount; slot++) {
                    int i = order[slot];
                    if (islands[i].processMutexKeys().length == 0) {
                        freeIndices[freeCount++] = i;
                        continue;
                    }
                    final int idx = i;
                    final SuperIsland island = islands[idx];
                    final ModWaveScope scope = scopes[idx];
                    final long[] startRef = new long[1];
                    Runnable onComplete = () -> {
                        if (startRef[0] != 0L) {
                            prepared.recordIslandCost(idx, System.nanoTime() - startRef[0]);
                        }
                        if (remaining.decrementAndGet() == 0) {
                            waveDone.complete(null);
                        }
                    };
                    boolean accepted = ModLaneCoordinator.submitExclusive(
                        pool,
                        island.processMutexKeys(),
                        () -> {
                            startRef[0] = System.nanoTime();
                            executeIslandOnWorker(worldId, island, scope);
                        },
                        onComplete);
                    if (!accepted) {
                        if (rejected == null) {
                            rejected = new ArrayList<>(4);
                        }
                        rejected.add(island);
                        onComplete.run();
                    }
                }
                if (freeCount > 0) {
                    freeOrder = freeIndices;
                    freeDeque = new AtomicLong(freeCount & 0xFFFFFFFFL);
                    final AtomicLong dequeRef = freeDeque;
                    int workerCount = Math.min(freeCount, pool.count());
                    int submitted = pool.submitGenericFanout(workerCount, ignored -> {
                        int pos;
                        while ((pos = claimHead(dequeRef)) >= 0) {
                            int idx = freeIndices[pos];
                            long t0 = System.nanoTime();
                            try {
                                executeIslandOnWorker(worldId, islands[idx], scopes[idx],
                                    prepared.checkerboardPlan(idx));
                            } finally {
                                prepared.recordIslandCost(idx, System.nanoTime() - t0);
                                if (remaining.decrementAndGet() == 0) {
                                    waveDone.complete(null);
                                }
                            }
                        }
                    }, NO_CANCEL);
                    if (submitted == 0) {
                        int pos;
                        while ((pos = claimHead(dequeRef)) >= 0) {
                            int idx = freeIndices[pos];
                            runInlineOrdered(islands[idx].units());
                            if (remaining.decrementAndGet() == 0) {
                                waveDone.complete(null);
                            }
                        }
                    }
                }
            }
        } catch (Throwable failure) {
            if (deferEntered && deferExit != null) {
                deferExit.run();
            }
            throw failure;
        }
        return new ActiveWave(level, worldId, domain, prepared, islands, freeOrder, scopes,
            freeDeque, remaining, waveDone, rejected, deferExit, deferEntered);
    }

    /** Executes a pre-partitioned {@link PreparedWave} on {@code pool} with optional host-thread
     * overlap work whose chunks are provably disjoint from every island in {@code prepared}. */
    public static void runPreparedWaveOnPool(WorkerPool pool, ServerLevel level,
                                             ModDomain.Kind domain, PreparedWave prepared,
                                             Runnable hostOverlapWork) {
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
                || (islandCount == 1 && pool.count() > 1 && prepared.checkerboardPlan(0) != null)
                || (islandCount == 1 && hostOverlapWork != null && pool.count() >= 1));
        if (!canParallel) {
            for (int i = 0; i < islandCount; i++) {
                runInlineOrdered(islands[i].units());
            }
            if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            return;
        }
        ActiveWave active = launchPreparedWaveAsync(pool, level, domain, prepared, true);
        if (active == null) {
            for (int i = 0; i < islandCount; i++) {
                runInlineOrdered(islands[i].units());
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
        heaviestBlockEntityIsland = null;
        heaviestEntityIsland = null;
    }

    private static boolean isCheckerboardBoundedTopoKey(String topoKey) {
        return topoKey == null || topoKey.isEmpty()
            || topoKey.startsWith("create:belt:")
            || topoKey.startsWith("create:fluid_tank:")
            || topoKey.startsWith("create:item_vault:");
    }

    /** Builds a 3x3 (9-color) checkerboard shard plan when {@code island} is an oversized,
     * mutex-free spatial island whose units stay within 1-chunk halos or bounded Create multiblocks. */
    static CheckerboardPlan buildCheckerboardPlan(String worldId, SuperIsland island) {
        if (island == null || island.processMutexKeys().length > 0
            || island.footprintChunks().size() < CHECKERBOARD_MIN_CHUNKS
            || island.units().size() < CHECKERBOARD_MIN_UNITS) {
            return null;
        }
        List<WorkUnit> units = island.units();
        boolean checkAdaptive = worldId != null && AdaptiveFootprintRegistry.hasWorld(worldId);
        Set<String> checkedGroups = checkAdaptive ? new HashSet<>(8) : null;
        LongOpenHashSet adaptiveScratch = checkAdaptive ? new LongOpenHashSet(4) : null;
        HashMap<String, int[]> localTopoBounds = null;
        List<WorkUnit> tailUnits = null;
        for (int i = 0, n = units.size(); i < n; i++) {
            WorkUnit u = units.get(i);
            String topoKey = u.topologyKey();
            boolean hasTopoKey = topoKey != null && !topoKey.isEmpty();
            if ((u.tier() != ModDomain.Tier.L1_5_TOPOLOGY && u.tier() != ModDomain.Tier.L2_REGION)
                || u.initialChunks() == null || u.initialChunks().length == 0
                || !isCheckerboardBoundedTopoKey(topoKey)) {
                return null;
            }
            int halo = u.haloRadius();
            if (halo > 1) {
                if (halo == 2 && !hasTopoKey) {
                    if (tailUnits == null) {
                        tailUnits = new ArrayList<>(4);
                    }
                    tailUnits.add(u);
                    continue;
                }
                return null;
            }
            if (checkAdaptive) {
                String group = u.circuitGroup();
                if (group != null && !group.isEmpty() && checkedGroups.add(group)) {
                    adaptiveScratch.clear();
                    AdaptiveFootprintRegistry.copyInto(worldId, group, adaptiveScratch);
                    if (!adaptiveScratch.isEmpty()) {
                        return null;
                    }
                }
            }
            if (hasTopoKey) {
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
                        return null;
                    }
                }
            }
        }
        HashMap<String, Long> localTopoAnchor = null;
        if (localTopoBounds != null) {
            localTopoAnchor = new HashMap<>(localTopoBounds.size() * 2);
            for (var e : localTopoBounds.entrySet()) {
                int[] b = e.getValue();
                int anchorCx = Math.floorDiv(b[0] + b[1], 2);
                int anchorCz = Math.floorDiv(b[2] + b[3], 2);
                localTopoAnchor.put(e.getKey(), ChunkPos.asLong(anchorCx, anchorCz));
            }
        }
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<WorkUnit>> byChunk =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(island.footprintChunks().size());
        for (int i = 0, n = units.size(); i < n; i++) {
            WorkUnit u = units.get(i);
            if (u.haloRadius() > 1) {
                continue;
            }
            String topoKey = u.topologyKey();
            long assignChunk = (localTopoAnchor != null && topoKey != null && !topoKey.isEmpty())
                ? localTopoAnchor.get(topoKey)
                : u.initialChunks()[0];
            List<WorkUnit> bucket = byChunk.get(assignChunk);
            if (bucket == null) {
                bucket = new ArrayList<>(8);
                byChunk.put(assignChunk, bucket);
            }
            bucket.add(u);
        }
        if (byChunk.size() < CHECKERBOARD_MIN_CHUNKS) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<WorkUnit[]>[] byColor = new List[CHECKERBOARD_COLORS];
        it.unimi.dsi.fastutil.longs.LongArrayList[] byColorKeys =
            new it.unimi.dsi.fastutil.longs.LongArrayList[CHECKERBOARD_COLORS];
        var it = byChunk.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            long ck = entry.getLongKey();
            int color = Math.floorMod(ChunkPos.getX(ck), 3) * 3 + Math.floorMod(ChunkPos.getZ(ck), 3);
            if (byColor[color] == null) {
                byColor[color] = new ArrayList<>(8);
                byColorKeys[color] = new it.unimi.dsi.fastutil.longs.LongArrayList(8);
            }
            List<WorkUnit> chunkUnits = entry.getValue();
            byColor[color].add(chunkUnits.toArray(new WorkUnit[0]));
            byColorKeys[color].add(ck);
        }
        WorkUnit[][][] colorShards = new WorkUnit[CHECKERBOARD_COLORS][][];
        long[][] colorChunkKeys = new long[CHECKERBOARD_COLORS][];
        int nonEmpty = 0;
        int maxShards = 0;
        for (int c = 0; c < CHECKERBOARD_COLORS; c++) {
            List<WorkUnit[]> list = byColor[c];
            if (list != null && !list.isEmpty()) {
                colorShards[c] = list.toArray(new WorkUnit[0][]);
                colorChunkKeys[c] = byColorKeys[c].toLongArray();
                nonEmpty++;
                if (list.size() > maxShards) {
                    maxShards = list.size();
                }
            }
        }
        WorkUnit[] tailArr = tailUnits != null && !tailUnits.isEmpty() ? tailUnits.toArray(new WorkUnit[0]) : null;
        return maxShards >= 2 ? new CheckerboardPlan(colorShards, colorChunkKeys, tailArr, nonEmpty, maxShards) : null;
    }

    private static void executeIslandOnWorker(String worldId, SuperIsland island, ModWaveScope scope) {
        executeIslandOnWorker(worldId, island, scope, null);
    }

    private static void executeIslandOnWorker(String worldId, SuperIsland island, ModWaveScope scope,
                                              CheckerboardPlan plan) {
        if (plan != null) {
            WorkerPool pool = SharedRuntime.shared().pool();
            if (pool != null && pool.accepting() && pool.count() >= 2) {
                executeCheckerboardIsland(pool, worldId, island, scope, plan);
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
            for (int i = 0, n = units.size(); i < n; i++) {
                WorkUnit u = units.get(i);
                try {
                    u.action().run();
                    localExecuted++;
                } catch (ModWaveScope.CrossIslandWriteException conflict) {
                    CROSS_ISLAND_CONFLICTS.incrementAndGet();
                    ISOLATED_FAILURES.incrementAndGet();
                } catch (Throwable fault) {
                    ISOLATED_FAILURES.incrementAndGet();
                    ModCircuitBreaker.recordFailure(u.circuitGroup(), u.domain(), u.tier(), fault);
                }
            }
        } finally {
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

    private static void executeCheckerboardIsland(WorkerPool pool, String worldId, SuperIsland island,
                                                  ModWaveScope parentScope, CheckerboardPlan plan) {
        String leaseDomain = "mod-topo:" + island.primaryFootprintKey();
        WorkUnit[][][] colorShards = plan.colorShards;
        long[][] colorChunkKeys = plan.colorChunkKeys;
        for (int c = 0; c < CHECKERBOARD_COLORS; c++) {
            WorkUnit[][] shards = colorShards[c];
            if (shards == null || shards.length == 0) {
                continue;
            }
            int shardCount = shards.length;
            if (shardCount == 1) {
                runUnitArrayWithScope(worldId, leaseDomain, shards[0], parentScope);
                continue;
            }
            long[] shardKeys = colorChunkKeys != null ? colorChunkKeys[c] : null;
            ModWaveScope[] childScopes = new ModWaveScope[shardCount];
            for (int i = 0; i < shardCount; i++) {
                childScopes[i] = shardKeys != null
                    ? parentScope.forkSubShard(shardKeys[i])
                    : parentScope.forkSubShard();
            }
            AtomicInteger cursor = new AtomicInteger(0);
            AtomicInteger remaining = new AtomicInteger(shardCount);
            CompletableFuture<Void> colorDone = new CompletableFuture<>();
            int helpers = Math.min(shardCount - 1, Math.max(1, pool.count() - 1));
            pool.submitGenericFanout(helpers, ignored -> {
                int doneLocal = 0;
                int s;
                while ((s = cursor.getAndIncrement()) < shardCount) {
                    runUnitArrayWithScope(worldId, leaseDomain, shards[s], childScopes[s]);
                    doneLocal++;
                }
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    colorDone.complete(null);
                }
            }, NO_CANCEL);
            int callerDone = 0;
            int s;
            while ((s = cursor.getAndIncrement()) < shardCount) {
                runUnitArrayWithScope(worldId, leaseDomain, shards[s], childScopes[s]);
                callerDone++;
            }
            if (callerDone > 0 && remaining.addAndGet(-callerDone) == 0) {
                colorDone.complete(null);
            }
            if (!colorDone.isDone()) {
                java.util.function.BooleanSupplier pump = cooperativePump;
                Thread waiter = Thread.currentThread();
                colorDone.whenComplete((ignored, err) -> LockSupport.unpark(waiter));
                int spins = 0;
                while (!colorDone.isDone()) {
                    boolean served = pump != null && pump.getAsBoolean();
                    if (!colorDone.isDone()) {
                        if (served || ++spins < 32) {
                            Thread.onSpinWait();
                        } else {
                            LockSupport.parkNanos(25_000L);
                        }
                    }
                }
            }
            for (int i = 0; i < shardCount; i++) {
                parentScope.mergeSubShard(childScopes[i]);
            }
        }
        if (plan.tailUnits != null && plan.tailUnits.length > 0) {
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
            for (int i = 0; i < units.length; i++) {
                WorkUnit u = units[i];
                try {
                    u.action().run();
                    localExecuted++;
                } catch (ModWaveScope.CrossIslandWriteException conflict) {
                    CROSS_ISLAND_CONFLICTS.incrementAndGet();
                    ISOLATED_FAILURES.incrementAndGet();
                } catch (Throwable fault) {
                    ISOLATED_FAILURES.incrementAndGet();
                    ModCircuitBreaker.recordFailure(u.circuitGroup(), u.domain(), u.tier(), fault);
                }
            }
        } finally {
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

    private static void runInlineOrdered(List<WorkUnit> units) {
        int localExecuted = 0;
        try {
            for (int i = 0, n = units.size(); i < n; i++) {
                WorkUnit u = units.get(i);
                try {
                    u.action().run();
                    localExecuted++;
                } catch (Throwable fault) {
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

    /** Executes one super-island under its bound ModWaveScope on the calling thread (worker or host). */
    public static void executeIslandOnCurrentThread(String worldId, SuperIsland island, ModWaveScope scope) {
        executeIslandOnWorker(worldId, island, scope, null);
    }

    /** Executes one super-island from {@code prepared} under its bound ModWaveScope, fanning out
     * via its precomputed checkerboard plan when eligible. */
    public static void executePreparedIslandOnCurrentThread(String worldId, PreparedWave prepared,
                                                            int islandIdx, ModWaveScope scope) {
        SuperIsland island = prepared.islands[islandIdx];
        executeIslandOnWorker(worldId, island, scope, prepared.checkerboardPlan(islandIdx));
    }

    /** Awaits {@code future} cooperatively on the calling thread while pumping host callbacks and stealing work. */
    public static void awaitFutureCooperatively(CompletableFuture<Void> future,
                                                java.util.function.BooleanSupplier stealWork) {
        if (future != null && !future.isDone()) {
            awaitWaveCooperatively(future, stealWork);
        }
    }

    private static void awaitWaveCooperatively(CompletableFuture<Void> waveDone,
                                               java.util.function.BooleanSupplier stealWork) {
        java.util.function.BooleanSupplier pump = cooperativePump;
        Thread waiter = Thread.currentThread();
        waveDone.whenComplete((ignored, err) -> LockSupport.unpark(waiter));
        int spins = 0;
        long parkNanos = INITIAL_WAIT_PARK_NANOS;
        while (!waveDone.isDone()) {
            boolean served = pump != null && pump.getAsBoolean();
            if (!waveDone.isDone() && !served && stealWork != null && stealWork.getAsBoolean()) {
                spins = 0;
                parkNanos = INITIAL_WAIT_PARK_NANOS;
                continue;
            }
            if (!waveDone.isDone()) {
                if (served) {
                    spins = 0;
                    parkNanos = INITIAL_WAIT_PARK_NANOS;
                    Thread.onSpinWait();
                } else if (++spins < 32) {
                    Thread.onSpinWait();
                } else {
                    LockSupport.parkNanos(parkNanos);
                    if (parkNanos < MAX_WAIT_PARK_NANOS) {
                        parkNanos = Math.min(MAX_WAIT_PARK_NANOS, parkNanos << 1);
                    }
                }
            }
        }
        waveDone.join();
        if (pump != null) {
            pump.getAsBoolean();
        }
    }

    private static int find(int[] parent, int x) {
        int r = x;
        while (parent[r] != r) {
            r = parent[r];
        }
        while (parent[x] != r) {
            int next = parent[x];
            parent[x] = r;
            x = next;
        }
        return r;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            if (ra < rb) {
                parent[rb] = ra;
            } else {
                parent[ra] = rb;
            }
        }
    }
}
