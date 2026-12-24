/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.PotentialCalculator;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongFunction;
import java.util.function.Supplier;

/** Parallelizes NaturalSpawner.spawnForChunk candidate probing across WorkerPool while keeping
 * SpawnState cap updates synchronized and committing actual addFreshEntityWithPassengers calls
 * sequentially on the owning world thread after the parallel wave finishes. */
public final class NaturalSpawnerParallelRuntime {

    /** Bridge on NaturalSpawner.SpawnState exposing backing maps for parallel createState merging
     * and lock-free category cap checks. */
    public interface SpawnStateBridge {
        Object2IntOpenHashMap<MobCategory> prts$mobCategoryCounts();

        PotentialCalculator prts$spawnPotential();

        int prts$spawnableChunkCount();

        int[] prts$snapshotCategoryCounts();

        default void prts$restoreCategoryCounts(int[] counts) {
        }

        LocalMobCapBridge prts$localMobCapBridge();

        boolean prts$canSpawnCategoryParallel(MobCategory classification, ChunkPos pos, int limit);

        void prts$prepareParallelReads(Set<EntityType<?>> spawnCostTypes);

        default void prts$ensureParallelReady(Set<EntityType<?>> spawnCostTypes) {
            prts$prepareParallelReads(spawnCostTypes);
        }
    }

    /** Bridge on LocalMobCapCalculator to install parallel-computed nearby-player lists, batch-merge
     * counts, and evaluate cached local mob caps lock-free. */
    public interface LocalMobCapBridge {
        void prts$putPlayersNear(long chunkPosLong, List<net.minecraft.server.level.ServerPlayer> players);

        void prts$addMobsBatch(long chunkPosLong, List<net.minecraft.server.level.ServerPlayer> players,
                              int[] counts, MobCategory[] categories);

        boolean prts$canSpawnParallel(MobCategory category, ChunkPos pos, int limit);

        default boolean prts$canSpawnWithLimit(MobCategory category, ChunkPos pos, int limit) {
            return prts$canSpawnParallel(category, pos, limit);
        }

        boolean prts$tryCommitLocalMob(ChunkPos pos, MobCategory category, int limit);

        void prts$addMobParallel(ChunkPos pos, MobCategory category);

        default void prts$prepareParallelViews() {
        }

        default void prts$syncFlatCapsFromCommit() {
        }

        default void prts$installFlatCaps(java.util.IdentityHashMap<net.minecraft.server.level.ServerPlayer, Integer> idxMap,
                                          int[] flatCounts) {
        }
    }

    /** Bridge on LocalMobCapCalculator.MobCounts for zero-boxing primitive delta additions and lock-free reads. */
    public interface MobCountsBridge {
        void prts$syncFromCounts();

        int prts$getCount(MobCategory category);

        void prts$addMany(MobCategory category, int delta);

        boolean prts$canSpawnAtomic(MobCategory category, int limit);

        void prts$incrementAtomic(MobCategory category);

        default void prts$setCount(MobCategory category, int count) {
        }
    }

    private record ChargeSample(BlockPos pos, double charge) {
    }

    private static final MobCategory[] MOB_CATEGORIES = MobCategory.values();
    private static final java.lang.invoke.MethodHandle ENTITY_GET_CLASSIFICATION = resolveGetClassification();
    private static final Object CHUNK_MISS = new Object();
    private static final int MIN_PARALLEL_STATE_ENTITIES = 256;
    private static final int MIN_PARALLEL_CHUNKS = 32;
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

    private static final ThreadLocal<SpawnBatch> ACTIVE_BATCH = new ThreadLocal<>();
    private static final ThreadLocal<SpawnBatch> REUSABLE_BATCH = new ThreadLocal<>();
    private static final ThreadLocal<ConcurrentLinkedQueue<Entity>> WORKER_DEFERRED_SPAWNS =
        new ThreadLocal<>();

    private static final AtomicLong PARALLEL_WAVES = new AtomicLong();
    private static final AtomicLong CHUNKS_PROBED_PARALLEL = new AtomicLong();
    private static final AtomicLong DEFERRED_SPAWNS_COMMITTED = new AtomicLong();
    private static final WeakHashMap<Object, Set<EntityType<?>>> SPAWN_COST_TYPES =
        new WeakHashMap<>();

    /** Invalidates cached biome spawn-cost sets at a /reload safe point. */
    public static void invalidateSpawnCostCache() {
        synchronized (SPAWN_COST_TYPES) {
            SPAWN_COST_TYPES.clear();
        }
    }

    private static Set<EntityType<?>> spawnCostTypesFor(ServerLevel level) {
        if (level == null) {
            return null;
        }
        var biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
        Object cacheKey = biomeSource != null ? biomeSource
            : level.registryAccess().registryOrThrow(Registries.BIOME);
        synchronized (SPAWN_COST_TYPES) {
            Set<EntityType<?>> cached = SPAWN_COST_TYPES.get(cacheKey);
            if (cached != null) {
                return cached;
            }
            Set<EntityType<?>> types = Collections.newSetFromMap(new IdentityHashMap<>());
            boolean scannedSource = false;
            if (biomeSource != null) {
                var possible = biomeSource.possibleBiomes();
                if (possible != null && !possible.isEmpty()) {
                    scannedSource = true;
                    for (var holder : possible) {
                        if (holder == null || !holder.isBound()) {
                            continue;
                        }
                        MobSpawnSettings settings = holder.value().getMobSettings();
                        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                            if (settings.getMobSpawnCost(type) != null) {
                                types.add(type);
                            }
                        }
                    }
                }
            }
            if (!scannedSource) {
                Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
                for (Biome biome : biomes) {
                    MobSpawnSettings settings = biome.getMobSettings();
                    for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                        if (settings.getMobSpawnCost(type) != null) {
                            types.add(type);
                        }
                    }
                }
            }
            SPAWN_COST_TYPES.put(cacheKey, types);
            return types;
        }
    }

    private static final class SpawnBatch {
        ServerLevel level;
        final List<LevelChunk> chunks = new ArrayList<>(4096);
        NaturalSpawner.SpawnState spawnState;
        boolean spawnFriendlies;
        boolean spawnEnemies;
        boolean spawnPassives;

        SpawnBatch(ServerLevel level) {
            this.level = level;
        }

        void reset(ServerLevel nextLevel) {
            this.level = nextLevel;
            this.chunks.clear();
            this.spawnState = null;
            this.spawnFriendlies = false;
            this.spawnEnemies = false;
            this.spawnPassives = false;
        }
    }

    private NaturalSpawnerParallelRuntime() {
    }

    /** Builds a vanilla-equivalent NaturalSpawner.SpawnState in parallel over WorkerPool without
     * per-entity lambda allocations, merging per-slot counts and spawn potentials deterministically. */
    public static NaturalSpawner.SpawnState createStateParallel(
            ServerLevel level,
            List<Entity> entities,
            LongFunction<LevelChunk> fullChunkLookup,
            LocalMobCapCalculator calculator,
            Supplier<NaturalSpawner.SpawnState> emptyStateFactory) {
        int count = entities.size();
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_STATE_ENTITIES || pool == null || !pool.accepting() || pool.count() < 2) {
            return null;
        }
        NaturalSpawner.SpawnState state = emptyStateFactory.get();
        if (!((Object) state instanceof SpawnStateBridge bridge)) {
            return null;
        }
        boolean fastParallelCaps = (Object) calculator instanceof LocalMobCapBridge
            && (Object) level.getChunkSource().chunkMap instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid.SpatialTrackerBridge;
        LocalMobCapBridge fastCapBridge = fastParallelCaps ? (LocalMobCapBridge) (Object) calculator : null;
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid fastGrid = fastParallelCaps
            ? ((io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid.SpatialTrackerBridge)
                (Object) level.getChunkSource().chunkMap).prts$trackerGrid()
            : null;
        IdentityHashMap<net.minecraft.server.level.ServerPlayer, Integer> flatPlayerIdx = null;
        double[] playerX = null;
        double[] playerZ = null;
        boolean[] playerSpectator = null;
        int playerCount = 0;
        int flatCapLen = 0;
        if (fastCapBridge != null && fastGrid != null) {
            List<net.minecraft.server.level.ServerPlayer> players = level.players();
            int pCount = players.size();
            playerCount = pCount;
            flatPlayerIdx = new IdentityHashMap<>(Math.max(16, pCount * 2));
            int viewDist = level.getServer() != null ? level.getServer().getPlayerList().getViewDistance() : 10;
            if (pCount <= 64) {
                playerX = new double[pCount];
                playerZ = new double[pCount];
                playerSpectator = new boolean[pCount];
            }
            for (int p = 0; p < pCount; p++) {
                net.minecraft.server.level.ServerPlayer sp = players.get(p);
                flatPlayerIdx.put(sp, p);
                fastGrid.syncEntity(sp, viewDist);
                if (playerX != null) {
                    playerX[p] = sp.getX();
                    playerZ[p] = sp.getZ();
                    playerSpectator[p] = sp.isSpectator();
                }
            }
            flatCapLen = pCount * MOB_CATEGORIES.length;
        } else {
            fastParallelCaps = false;
        }
        Set<EntityType<?>> spawnCostTypes = spawnCostTypesFor(level);
        boolean anySpawnCost = spawnCostTypes == null || !spawnCostTypes.isEmpty();
        int catLen = MOB_CATEGORIES.length;
        int maxSlots = Math.min(24, pool.count());
        int[][] slotCats = new int[maxSlots][catLen];
        long[][] slotCkKeys = new long[maxSlots][];
        Object[][] slotCkVals = new Object[maxSlots][];
        @SuppressWarnings("unchecked")
        Long2ObjectOpenHashMap<int[]>[] slotChunkMobs = new Long2ObjectOpenHashMap[maxSlots];
        @SuppressWarnings("unchecked")
        List<ChargeSample>[] slotCharges = new List[maxSlots];

        int usedSlots = pool.parallelForIndexed(count, 128, maxSlots, (slot, from, to) -> {
            int[] cats = slotCats[slot];
            long[] ckKeys = slotCkKeys[slot];
            Object[] ckVals = slotCkVals[slot];
            if (ckKeys == null) {
                ckKeys = new long[2048];
                ckVals = new Object[2048];
                slotCkKeys[slot] = ckKeys;
                slotCkVals[slot] = ckVals;
            }
            Long2ObjectOpenHashMap<int[]> chunkMobs = slotChunkMobs[slot];
            if (chunkMobs == null) {
                chunkMobs = new Long2ObjectOpenHashMap<>(256);
                slotChunkMobs[slot] = chunkMobs;
            }
            List<ChargeSample> charges = slotCharges[slot];
            long lastChunkKey = Long.MIN_VALUE;
            Object lastChunkObj = null;
            int[] lastPerChunk = null;
            for (int i = from; i < to; i++) {
                Entity entity = entities.get(i);
                if (entity == null) {
                    continue;
                }
                EntityType<?> entityType = entity.getType();
                MobCategory cat = classificationOf(entity);
                if (cat == MobCategory.MISC) {
                    continue;
                }
                boolean isMob = entity instanceof Mob;
                if (isMob) {
                    Mob mob = (Mob) entity;
                    if (mob.isPersistenceRequired() || mob.requiresCustomPersistence()) {
                        continue;
                    }
                }
                BlockPos blockPos = entity.blockPosition();
                long chunkKey = ChunkPos.asLong(blockPos);
                Object cached;
                if (chunkKey == lastChunkKey) {
                    cached = lastChunkObj;
                } else {
                    int idx = (((int) chunkKey) ^ (((int) (chunkKey >>> 32)) * 31)) & 2047;
                    if (ckKeys[idx] == chunkKey && ckVals[idx] != null) {
                        cached = ckVals[idx];
                    } else {
                        LevelChunk lookedUp = fullChunkLookup.apply(chunkKey);
                        cached = lookedUp != null ? lookedUp : CHUNK_MISS;
                        ckKeys[idx] = chunkKey;
                        ckVals[idx] = cached;
                    }
                    lastChunkKey = chunkKey;
                    lastChunkObj = cached;
                    lastPerChunk = null;
                }
                if (cached == CHUNK_MISS) {
                    continue;
                }
                if (anySpawnCost && (spawnCostTypes == null || spawnCostTypes.contains(entityType))) {
                    LevelChunk chunk = (LevelChunk) cached;
                    Biome biome = chunk.getNoiseBiome(
                        QuartPos.fromBlock(blockPos.getX()),
                        QuartPos.fromBlock(blockPos.getY()),
                        QuartPos.fromBlock(blockPos.getZ())).value();
                    MobSpawnSettings.MobSpawnCost cost = biome.getMobSettings().getMobSpawnCost(entityType);
                    if (cost != null) {
                        if (charges == null) {
                            charges = new ArrayList<>(64);
                            slotCharges[slot] = charges;
                        }
                        charges.add(new ChargeSample(blockPos, cost.charge()));
                    }
                }
                int ord = cat.ordinal();
                cats[ord]++;
                if (isMob) {
                    int[] perChunk = lastPerChunk;
                    if (perChunk == null) {
                        perChunk = chunkMobs.get(chunkKey);
                        if (perChunk == null) {
                            perChunk = new int[catLen];
                            chunkMobs.put(chunkKey, perChunk);
                        }
                        lastPerChunk = perChunk;
                    }
                    perChunk[ord]++;
                }
            }
        });

        Object2IntOpenHashMap<MobCategory> mobCounts = bridge.prts$mobCategoryCounts();
        PotentialCalculator potential = bridge.prts$spawnPotential();
        if (fastParallelCaps) {
            final IdentityHashMap<net.minecraft.server.level.ServerPlayer, Integer> pIdxMap = flatPlayerIdx;
            final io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid grid = fastGrid;
            final double[] livePx = playerX;
            final double[] livePz = playerZ;
            final boolean[] liveSpec = playerSpectator;
            final int livePCount = playerCount;
            final int totalFlat = flatCapLen;
            int[][] slotPlayerCaps = new int[usedSlots][];
            if (totalFlat > 0) {
                pool.parallelFor(usedSlots, 1, (sFrom, sTo) -> {
                    for (int s = sFrom; s < sTo; s++) {
                        Long2ObjectOpenHashMap<int[]> cm = slotChunkMobs[s];
                        if (cm == null || cm.isEmpty()) {
                            continue;
                        }
                        int[] localCaps = new int[totalFlat];
                        slotPlayerCaps[s] = localCaps;
                        var it = Long2ObjectMaps.fastIterator(cm);
                        if (livePx != null) {
                            while (it.hasNext()) {
                                var entry = it.next();
                                long ck = entry.getLongKey();
                                double mx = (ChunkPos.getX(ck) << 4) + 8;
                                double mz = (ChunkPos.getZ(ck) << 4) + 8;
                                int[] counts = entry.getValue();
                                for (int p = 0; p < livePCount; p++) {
                                    if (liveSpec[p]) {
                                        continue;
                                    }
                                    double dx = mx - livePx[p];
                                    double dz = mz - livePz[p];
                                    if (dx * dx + dz * dz < 16384.0D) {
                                        int base = p * catLen;
                                        for (int c = 0; c < catLen; c++) {
                                            localCaps[base + c] += counts[c];
                                        }
                                    }
                                }
                            }
                        } else {
                            while (it.hasNext()) {
                                var entry = it.next();
                                int[] counts = entry.getValue();
                                grid.forEachNearPlayerCloseForSpawning(entry.getLongKey(), sp -> {
                                    Integer pIdx = pIdxMap.get(sp);
                                    if (pIdx != null) {
                                        int base = pIdx * catLen;
                                        for (int c = 0; c < catLen; c++) {
                                            localCaps[base + c] += counts[c];
                                        }
                                    }
                                });
                            }
                        }
                    }
                });
            }
            int[] mergedCaps = new int[totalFlat];
            for (int s = 0; s < usedSlots; s++) {
                int[] localCaps = slotPlayerCaps[s];
                if (localCaps != null) {
                    for (int i = 0; i < totalFlat; i++) {
                        mergedCaps[i] += localCaps[i];
                    }
                }
                int[] cats = slotCats[s];
                for (int c = 0; c < catLen; c++) {
                    if (cats[c] > 0) {
                        mobCounts.addTo(MOB_CATEGORIES[c], cats[c]);
                    }
                }
                List<ChargeSample> charges = slotCharges[s];
                if (charges != null) {
                    for (int i = 0, n = charges.size(); i < n; i++) {
                        ChargeSample sample = charges.get(i);
                        potential.addCharge(sample.pos(), sample.charge());
                    }
                }
            }
            fastCapBridge.prts$installFlatCaps(flatPlayerIdx, mergedCaps);
            bridge.prts$prepareParallelReads(spawnCostTypes);
            return state;
        }
        Long2ObjectOpenHashMap<int[]> mergedChunkMobs = new Long2ObjectOpenHashMap<>(4096);
        for (int s = 0; s < usedSlots; s++) {
            int[] cats = slotCats[s];
            for (int c = 0; c < catLen; c++) {
                if (cats[c] > 0) {
                    mobCounts.addTo(MOB_CATEGORIES[c], cats[c]);
                }
            }
            List<ChargeSample> charges = slotCharges[s];
            if (charges != null) {
                for (int i = 0, n = charges.size(); i < n; i++) {
                    ChargeSample sample = charges.get(i);
                    potential.addCharge(sample.pos(), sample.charge());
                }
            }
            Long2ObjectOpenHashMap<int[]> cm = slotChunkMobs[s];
            if (cm != null && !cm.isEmpty()) {
                var it = Long2ObjectMaps.fastIterator(cm);
                while (it.hasNext()) {
                    var entry = it.next();
                    long ck = entry.getLongKey();
                    int[] src = entry.getValue();
                    int[] dst = mergedChunkMobs.get(ck);
                    if (dst == null) {
                        mergedChunkMobs.put(ck, src);
                    } else {
                        for (int c = 0; c < catLen; c++) {
                            dst[c] += src[c];
                        }
                    }
                }
            }
        }
        if (!mergedChunkMobs.isEmpty()) {
            int mCount = mergedChunkMobs.size();
            if (mCount >= 64
                && (Object) calculator instanceof LocalMobCapBridge capBridge
                && (Object) level.getChunkSource().chunkMap instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid.SpatialTrackerBridge trackerBridge) {
                long[] chunkKeys = new long[mCount];
                int[][] chunkCounts = new int[mCount][];
                int idx = 0;
                var mit = Long2ObjectMaps.fastIterator(mergedChunkMobs);
                while (mit.hasNext()) {
                    var entry = mit.next();
                    chunkKeys[idx] = entry.getLongKey();
                    chunkCounts[idx] = entry.getValue();
                    idx++;
                }
                @SuppressWarnings("unchecked")
                List<net.minecraft.server.level.ServerPlayer>[] nearArr = new List[mCount];
                pool.parallelFor(mCount, 32, (from, to) -> {
                    for (int i = from; i < to; i++) {
                        nearArr[i] = trackerBridge.prts$playersCloseForSpawning(new ChunkPos(chunkKeys[i]));
                    }
                });
                for (int i = 0; i < mCount; i++) {
                    List<net.minecraft.server.level.ServerPlayer> near = nearArr[i];
                    if (near == null || near.isEmpty()) {
                        continue;
                    }
                    capBridge.prts$addMobsBatch(chunkKeys[i], near, chunkCounts[i], MOB_CATEGORIES);
                }
            } else {
                var mit = Long2ObjectMaps.fastIterator(mergedChunkMobs);
                while (mit.hasNext()) {
                    var entry = mit.next();
                    ChunkPos cp = new ChunkPos(entry.getLongKey());
                    int[] counts = entry.getValue();
                    for (int c = 0; c < catLen; c++) {
                        int n = counts[c];
                        if (n > 0) {
                            MobCategory cat = MOB_CATEGORIES[c];
                            for (int k = 0; k < n; k++) {
                                calculator.addMob(cp, cat);
                            }
                        }
                    }
                }
            }
        }
        bridge.prts$prepareParallelReads(spawnCostTypes);
        return state;
    }

    /** Returns true on a worker thread executing parallel NaturalSpawner probing. */
    public static boolean isWorkerActive() {
        return WORKER_DEFERRED_SPAWNS.get() != null;
    }

    /** Defers addFreshEntityWithPassengers on a spawn worker until post-wave sequential commit. */
    public static boolean tryDeferSpawn(Entity entity) {
        ConcurrentLinkedQueue<Entity> queue = WORKER_DEFERRED_SPAWNS.get();
        if (queue == null || entity == null) {
            return false;
        }
        queue.add(entity);
        return true;
    }

    /** Opens a per-tick natural spawn batch for one ServerLevel. */
    public static void beginSpawnBatch(ServerLevel level) {
        if (!KernelSettings.entityParallel() || level == null) {
            ACTIVE_BATCH.remove();
            return;
        }
        SpawnBatch batch = REUSABLE_BATCH.get();
        if (batch == null) {
            batch = new SpawnBatch(level);
            REUSABLE_BATCH.set(batch);
        } else {
            batch.reset(level);
        }
        ACTIVE_BATCH.set(batch);
    }

    /** Enqueues one eligible chunk for parallel NaturalSpawner.spawnForChunk execution. */
    public static boolean enqueueSpawnChunk(ServerLevel level, LevelChunk chunk,
                                            NaturalSpawner.SpawnState spawnState,
                                            boolean spawnFriendlies, boolean spawnEnemies,
                                            boolean spawnPassives) {
        SpawnBatch batch = ACTIVE_BATCH.get();
        if (batch == null || batch.level != level || chunk == null || spawnState == null) {
            return false;
        }
        batch.spawnState = spawnState;
        batch.spawnFriendlies = spawnFriendlies;
        batch.spawnEnemies = spawnEnemies;
        batch.spawnPassives = spawnPassives;
        batch.chunks.add(chunk);
        return true;
    }

    /** Flushes the collected spawn batch across WorkerPool and commits spawned entities sequentially. */
    public static void finishSpawnBatch(ServerLevel level) {
        SpawnBatch batch = ACTIVE_BATCH.get();
        if (batch == null || batch.level != level) {
            return;
        }
        ACTIVE_BATCH.remove();
        int count = batch.chunks.size();
        if (count == 0 || batch.spawnState == null) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_CHUNKS || pool == null || !pool.accepting() || pool.count() < 2) {
            for (int i = 0; i < count; i++) {
                NaturalSpawner.spawnForChunk(level, batch.chunks.get(i), batch.spawnState,
                    batch.spawnFriendlies, batch.spawnEnemies, batch.spawnPassives);
            }
            return;
        }
        int[] commitCatCounts = null;
        int commitSpawnableChunks = 0;
        LocalMobCapBridge commitLocalCap = null;
        int[] effectiveLimits = null;
        if ((Object) batch.spawnState instanceof SpawnStateBridge ssb) {
            commitCatCounts = ssb.prts$snapshotCategoryCounts();
            commitSpawnableChunks = ssb.prts$spawnableChunkCount();
            commitLocalCap = ssb.prts$localMobCapBridge();
            effectiveLimits = resolveEffectiveLimits(level);
            if (!hasAnyCategoryHeadroom(batch.spawnFriendlies, batch.spawnEnemies,
                    batch.spawnPassives, commitCatCounts, commitSpawnableChunks, effectiveLimits)) {
                return;
            }
            ssb.prts$ensureParallelReady(spawnCostTypesFor(level));
        }
        String worldId = level.dimension().location().toString();
        ConcurrentLinkedQueue<Entity> pendingSpawns = new ConcurrentLinkedQueue<>();
        WorkerPool.RangeTask sliceRunner = (start, end) -> {
            WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t
                ? t : null;
            boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("natural-spawn:" + worldId);
                OwnerBodyMarker.enter();
            }
            if (wt != null) {
                wt.chunkDemandActive = true;
            }
            WORKER_DEFERRED_SPAWNS.set(pendingSpawns);
            long sliceSeed = batch.chunks.get(start).getPos().toLong()
                ^ (((long) start) * 0x9E3779B97F4A7C15L);
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext
                .enter(level, "natural_spawn", sliceSeed);
            try {
                for (int i = start; i < end; i++) {
                    NaturalSpawner.spawnForChunk(level, batch.chunks.get(i), batch.spawnState,
                        batch.spawnFriendlies, batch.spawnEnemies, batch.spawnPassives);
                }
            } finally {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext.exit();
                WORKER_DEFERRED_SPAWNS.remove();
                if (enteredPermit) {
                    OwnerBodyMarker.exit();
                    OwnerUnitPermit.exit();
                }
                if (wt != null) {
                    wt.chunkDemandActive = priorChunkDemand;
                    wt.clearChunkCache();
                }
            }
        };
        java.util.concurrent.atomic.AtomicReference<Throwable> firstFailure =
            new java.util.concurrent.atomic.AtomicReference<>();
        int grain = 8;
        int totalSlices = (count + grain - 1) / grain;
        boolean[] failedSlices = new boolean[totalSlices];
        if (!ArclightServer.isPrimaryThread()) {
            pool.parallelFor(count, grain, (start, end) -> {
                try {
                    sliceRunner.run(start, end);
                } catch (Throwable thrown) {
                    int sFrom = start / grain;
                    int sTo = Math.min(totalSlices - 1, Math.max(sFrom, (end - 1) / grain));
                    for (int s = sFrom; s <= sTo; s++) {
                        failedSlices[s] = true;
                    }
                    firstFailure.compareAndSet(null, thrown);
                }
            });
        } else {
            java.util.concurrent.atomic.AtomicInteger cursor = new java.util.concurrent.atomic.AtomicInteger(0);
            java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(totalSlices);
            CompletableFuture<Void> waveDone = new CompletableFuture<>();
            int workers = Math.min(pool.count(), totalSlices);
            int submitted = pool.submitGenericFanout(workers, ignored -> {
                int doneLocal = 0;
                try {
                    int s;
                    while ((s = cursor.getAndIncrement()) < totalSlices) {
                        int from = s * grain;
                        try {
                            sliceRunner.run(from, Math.min(count, from + grain));
                        } catch (Throwable thrown) {
                            failedSlices[s] = true;
                            firstFailure.compareAndSet(null, thrown);
                        } finally {
                            doneLocal++;
                        }
                    }
                } finally {
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        waveDone.complete(null);
                    }
                }
            }, NO_CANCEL);
            if (submitted == 0) {
                sliceRunner.run(0, count);
            } else {
                net.minecraft.server.MinecraftServer server = level.getServer();
                boolean onHost = server != null && Thread.currentThread() == server.getRunningThread();
                Thread waiter = Thread.currentThread();
                waveDone.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
                // Keep natural spawn slices on worker threads so the server thread services demands
                // instead of burning main-thread CPU; rescue straggler slices only after 2 ms.
                long yieldNanos = (onHost && submitted >= 2) ? 2_000_000L : 40_000L;
                long cooldownNanos = (onHost && submitted >= 2) ? 500_000L : 0L;
                long stealAfter = System.nanoTime() + yieldNanos;
                OwnerReadDemand.enterWaveDeferral();
                try {
                    int spins = 0;
                    long parkNanos = 10_000L;
                    while (!waveDone.isDone()) {
                        boolean serviced = OwnerReadDemand.service();
                        if (onHost) {
                            OwnerHostEventDispatch.service();
                            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                                .drainWorkerSupportQueue(server);
                        }
                        if (!waveDone.isDone()) {
                            if (serviced) {
                                spins = 0;
                                parkNanos = 10_000L;
                                Thread.onSpinWait();
                                continue;
                            }
                            if (System.nanoTime() >= stealAfter) {
                                int s = cursor.getAndIncrement();
                                if (s < totalSlices) {
                                    int from = s * grain;
                                    try {
                                        sliceRunner.run(from, Math.min(count, from + grain));
                                    } catch (Throwable thrown) {
                                        failedSlices[s] = true;
                                        firstFailure.compareAndSet(null, thrown);
                                    } finally {
                                        if (remaining.decrementAndGet() == 0) {
                                            waveDone.complete(null);
                                        }
                                    }
                                    if (cooldownNanos > 0L) {
                                        stealAfter = System.nanoTime() + cooldownNanos;
                                    }
                                    spins = 0;
                                    parkNanos = 10_000L;
                                    continue;
                                }
                            }
                            if (++spins < 32) {
                                Thread.onSpinWait();
                            } else {
                                java.util.concurrent.locks.LockSupport.parkNanos(parkNanos);
                                if (parkNanos < 250_000L) {
                                    parkNanos = Math.min(250_000L, parkNanos << 1);
                                }
                            }
                        }
                    }
                    waveDone.join();
                    OwnerReadDemand.service();
                    if (onHost) {
                        OwnerHostEventDispatch.service();
                        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                            .drainWorkerSupportQueue(server);
                    }
                } finally {
                    OwnerReadDemand.exitWaveDeferral();
                }
            }
        }
        PARALLEL_WAVES.incrementAndGet();
        CHUNKS_PROBED_PARALLEL.addAndGet(count);

        Entity spawned;
        int committed = 0;
        while ((spawned = pendingSpawns.poll()) != null) {
            if (spawned.isRemoved() || level.getEntity(spawned.getUUID()) != null) {
                continue;
            }
            if (commitCatCounts != null && effectiveLimits != null
                && !admitCommitSpawn(classificationOf(spawned), spawned.chunkPosition(),
                    commitCatCounts, commitSpawnableChunks, effectiveLimits, commitLocalCap)) {
                continue;
            }
            ((io.izzel.arclight.common.bridge.core.world.level.WorldBridge) level)
                .bridge$pushAddEntityReason(org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.NATURAL);
            level.addFreshEntityWithPassengers(spawned);
            committed++;
        }
        if (committed > 0) {
            DEFERRED_SPAWNS_COMMITTED.addAndGet(committed);
        }

        // Reconcile SpawnState and LocalMobCapCalculator to exact post-commit totals before
        // running any failed slice serially so fallback cannot overshoot global or local caps.
        if ((Object) batch.spawnState instanceof SpawnStateBridge ssb && commitCatCounts != null) {
            ssb.prts$restoreCategoryCounts(commitCatCounts);
        }
        if (commitLocalCap != null) {
            commitLocalCap.prts$syncFlatCapsFromCommit();
        }
        Throwable workerFailure = firstFailure.get();
        if (workerFailure != null) {
            ArclightServer.LOGGER.warn("Parallel natural spawn slice fell back to serial after worker exception",
                workerFailure);
            for (int s = 0; s < totalSlices; s++) {
                if (!failedSlices[s]) {
                    continue;
                }
                int from = s * grain;
                int to = Math.min(count, from + grain);
                for (int i = from; i < to; i++) {
                    NaturalSpawner.spawnForChunk(level, batch.chunks.get(i), batch.spawnState,
                        batch.spawnFriendlies, batch.spawnEnemies, batch.spawnPassives);
                }
            }
        }
    }

    public static MobCategory classificationOf(Entity entity) {
        if (ENTITY_GET_CLASSIFICATION != null) {
            try {
                MobCategory cat = (MobCategory) ENTITY_GET_CLASSIFICATION.invokeExact(entity, true);
                if (cat != null) {
                    return cat;
                }
            } catch (Throwable ignored) {
                // Fall back to entity type category if NeoForge extension call fails.
            }
        }
        return entity.getType().getCategory();
    }

    private static java.lang.invoke.MethodHandle resolveGetClassification() {
        try {
            return java.lang.invoke.MethodHandles.publicLookup().findVirtual(
                Entity.class, "getClassification",
                java.lang.invoke.MethodType.methodType(MobCategory.class, boolean.class));
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean hasAnyCategoryHeadroom(boolean spawnFriendlies, boolean spawnEnemies,
                                          boolean spawnPassives, int[] commitCatCounts,
                                          int commitSpawnableChunks, int[] effectiveLimits) {
        if (commitCatCounts == null || effectiveLimits == null) {
            return true;
        }
        for (int i = 0; i < MOB_CATEGORIES.length; i++) {
            MobCategory cat = MOB_CATEGORIES[i];
            if (cat == MobCategory.MISC) {
                continue;
            }
            if ((!spawnFriendlies && cat.isFriendly())
                || (!spawnEnemies && !cat.isFriendly())
                || (!spawnPassives && cat.isPersistent())) {
                continue;
            }
            int limit = effectiveLimits[i];
            if (limit > 0 && commitCatCounts[i] < (limit * commitSpawnableChunks / 289)) {
                return true;
            }
        }
        return false;
    }

    static boolean admitCommitSpawn(MobCategory cat, ChunkPos pos,
                                    int[] commitCatCounts, int commitSpawnableChunks,
                                    int[] effectiveLimits, LocalMobCapBridge commitLocalCap) {
        if (cat == null || cat == MobCategory.MISC) {
            return true;
        }
        int ord = cat.ordinal();
        int limit = effectiveLimits[ord];
        int globalCap = limit * commitSpawnableChunks / 289;
        if (limit <= 0 || commitCatCounts[ord] >= globalCap) {
            return false;
        }
        if (commitLocalCap != null && !commitLocalCap.prts$tryCommitLocalMob(pos, cat, limit)) {
            return false;
        }
        commitCatCounts[ord]++;
        return true;
    }

    private static int[] resolveEffectiveLimits(ServerLevel level) {
        int[] limits = new int[MOB_CATEGORIES.length];
        org.bukkit.World bukkitWorld = ((io.izzel.arclight.common.bridge.inject.InjectLevelBridge) level)
            .bridge$getWorldOrNull();
        for (int i = 0; i < MOB_CATEGORIES.length; i++) {
            MobCategory cat = MOB_CATEGORIES[i];
            int limit = cat.getMaxInstancesPerChunk();
            org.bukkit.entity.SpawnCategory spawnCategory =
                org.bukkit.craftbukkit.v.util.CraftSpawnCategory.toBukkit(cat);
            if (bukkitWorld != null
                && org.bukkit.craftbukkit.v.util.CraftSpawnCategory.isValidForLimits(spawnCategory)) {
                limit = bukkitWorld.getSpawnLimit(spawnCategory);
            }
            limits[i] = limit;
        }
        return limits;
    }

    public static long parallelWaves() {
        return PARALLEL_WAVES.get();
    }

    public static long chunksProbedParallel() {
        return CHUNKS_PROBED_PARALLEL.get();
    }

    public static long deferredSpawnsCommitted() {
        return DEFERRED_SPAWNS_COMMITTED.get();
    }
}
