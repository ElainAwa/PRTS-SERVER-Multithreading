/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.dag.RegionTickDagRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopology;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopologyWiring;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityTickList;
import org.spigotmc.ActivationRange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Region-batched parallel entity execution runtime implementing batch-level kernel frame
 * amortization for large worlds (>=512 ticking entities). Replaces per-entity single-row plan/
 * ticket/effect-string bookkeeping with one wave-scoped K1/K2/K4/POI conflict DAG across the
 * shared {@link WorkerPool}, while keeping exact entity admission, side-effect isolation,
 * deterministic seat-order flush, and serial fallback for players, vehicles, inactive entities,
 * and foreign/modded AI. */
public final class RegionEntityBatchRuntime {

    private static final int MIN_BATCH_ENTITIES = 16;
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

    private static final class PreparedWave {
        final ServerLevel level;
        final int serverTick;
        final boolean activationCheck;
        final Predicate<Entity> shouldDiscard;
        final Entity[] parallelArr;
        final boolean[] inactiveTickFlags;
        final int parallelCount;
        final int activeParallelCount;
        final int inactiveParallelCount;
        final OwnerWorkerSideEffects[] sideEffects;
        final AtomicLongArray fxBits;
        final AtomicBoolean anyPortal;
        final AtomicBoolean anyFailure;
        final Throwable[] failures;
        final Entity[] serialArr;
        final int serialCount;
        final ModTopologyRuleRegistry.Resolution[] preResolvedSerial;
        final boolean[] workerPostRan;
        final boolean[] workerPreCanceled;
        final UnifiedModLaunch unifiedModLaunch;
        final boolean soloPre;
        final boolean hostPreSkipped;
        final boolean soloPost;
        final io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
            preparedPlayerWave;
        final RegionTickDagRuntime.PreLaunchedBeDag preBeDag;
        final RegionTopology.MacroRegionSnapshot macroRegionSnapshot;
        final byte[] parallelRegionOf;
        final long borderProtectedMask;
        final int macroRegionCount;

        PreparedWave(ServerLevel level, int serverTick, boolean activationCheck,
                     Predicate<Entity> shouldDiscard, Entity[] parallelArr,
                     boolean[] inactiveTickFlags, int parallelCount, int activeParallelCount,
                     int inactiveParallelCount,
                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                     AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] failures,
                     boolean[] workerPostRan, boolean[] workerPreCanceled,
                     Entity[] serialArr, int serialCount,
                     ModTopologyRuleRegistry.Resolution[] preResolvedSerial,
                     UnifiedModLaunch unifiedModLaunch,
                     boolean soloPre, boolean hostPreSkipped, boolean soloPost,
                     io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
                         preparedPlayerWave,
                     RegionTickDagRuntime.PreLaunchedBeDag preBeDag,
                     RegionTopology.MacroRegionSnapshot macroRegionSnapshot,
                     byte[] parallelRegionOf, long borderProtectedMask, int macroRegionCount) {
            this.level = level;
            this.serverTick = serverTick;
            this.activationCheck = activationCheck;
            this.shouldDiscard = shouldDiscard;
            this.parallelArr = parallelArr;
            this.inactiveTickFlags = inactiveTickFlags;
            this.parallelCount = parallelCount;
            this.activeParallelCount = activeParallelCount;
            this.inactiveParallelCount = inactiveParallelCount;
            this.sideEffects = sideEffects;
            this.fxBits = fxBits;
            this.anyPortal = anyPortal;
            this.anyFailure = anyFailure;
            this.failures = failures;
            this.workerPostRan = workerPostRan;
            this.workerPreCanceled = workerPreCanceled;
            this.serialArr = serialArr;
            this.serialCount = serialCount;
            this.preResolvedSerial = preResolvedSerial;
            this.unifiedModLaunch = unifiedModLaunch;
            this.soloPre = soloPre;
            this.hostPreSkipped = hostPreSkipped;
            this.soloPost = soloPost;
            this.preparedPlayerWave = preparedPlayerWave;
            this.preBeDag = preBeDag;
            this.macroRegionSnapshot = macroRegionSnapshot;
            this.parallelRegionOf = parallelRegionOf;
            this.borderProtectedMask = borderProtectedMask;
            this.macroRegionCount = macroRegionCount;
        }
    }

    record SeparatedEntityWaves(ModTopologyWaveRuntime.PreparedWave boundedWave,
                                ModTopologyWaveRuntime.PreparedWave laneWave) {
    }

    private static final class ModEntityRunState {
        OwnerWorkerSideEffects[] sideEffects;
        boolean[] workerPostRan;
        boolean[] workerPreCanceled;
        boolean[] unitExecuted;
        final AtomicBoolean anyFx = new AtomicBoolean();
        final AtomicBoolean anyPortal = new AtomicBoolean();
        volatile MacroRegionParTracker parTracker;
    }

    private static final class BoundedEntityAction implements Runnable {
        final int candidateIdx;
        private final Entity entity;
        private final ServerLevel level;
        private final int[] candidateSlot;
        private final ModEntityRunState state;
        private final boolean workerPreNeeded;
        private final boolean soloPost;

        BoundedEntityAction(int candidateIdx, Entity entity, ServerLevel level,
                            int[] candidateSlot, ModEntityRunState state,
                            boolean workerPreNeeded, boolean soloPost) {
            this.candidateIdx = candidateIdx;
            this.entity = entity;
            this.level = level;
            this.candidateSlot = candidateSlot;
            this.state = state;
            this.workerPreNeeded = workerPreNeeded;
            this.soloPost = soloPost;
        }

        @Override
        public void run() {
            int unitIdx = candidateSlot[candidateIdx];
            if (unitIdx < 0 || entity.isRemoved()) {
                return;
            }
            runModEntityUnitBody(level, entity, unitIdx, state, workerPreNeeded, soloPost);
        }
    }

    /** Captures a mod-entity wave overlapped with the primary vanilla entity wave to remove the
     * inter-wave barrier between vanilla and modded entities. */
    private static final class UnifiedModLaunch {
        final List<Entity> modEntities;
        final OwnerWorkerSideEffects[] modSideEffects;
        final boolean[] modWorkerPostRan;
        final boolean[] modWorkerPreCanceled;
        final boolean[] modUnitExecuted;
        final AtomicBoolean modAnyFx;
        final AtomicBoolean modAnyPortal;
        final ModEntityRunState runState;
        final ModTopologyWaveRuntime.PreparedWave preparedModWave;
        final ModTopologyWaveRuntime.PreparedWave preparedLaneWave;
        final long budgetTickSeq;
        List<Entity> remainingHostSerial;
        ModTopologyWaveRuntime.ActiveWave activeWave;

        UnifiedModLaunch(List<Entity> modEntities, OwnerWorkerSideEffects[] modSideEffects,
                         boolean[] modWorkerPostRan, boolean[] modWorkerPreCanceled,
                         boolean[] modUnitExecuted, AtomicBoolean modAnyFx, AtomicBoolean modAnyPortal,
                         ModEntityRunState runState,
                         ModTopologyWaveRuntime.PreparedWave preparedModWave,
                         ModTopologyWaveRuntime.PreparedWave preparedLaneWave,
                         List<Entity> remainingHostSerial, long budgetTickSeq) {
            this.modEntities = modEntities;
            this.modSideEffects = modSideEffects;
            this.modWorkerPostRan = modWorkerPostRan;
            this.modWorkerPreCanceled = modWorkerPreCanceled;
            this.modUnitExecuted = modUnitExecuted;
            this.modAnyFx = modAnyFx;
            this.modAnyPortal = modAnyPortal;
            this.runState = runState;
            this.preparedModWave = preparedModWave;
            this.preparedLaneWave = preparedLaneWave;
            this.remainingHostSerial = remainingHostSerial;
            this.budgetTickSeq = budgetTickSeq;
        }
    }

    public static final String UNIFIED_ENTITY_DAG_PROPERTY = "arclight.prts.unifiedEntityDag";

    private static boolean unifiedEntityDagEnabled() {
        String raw = System.getProperty(UNIFIED_ENTITY_DAG_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    /** One cluster of vanilla entities (either one conflict component in ascending seat order or
     * a <=32-entity 2x2-chunk independent bucket) scheduled directly inside the unified Entity DAG. */
    private static final class VanillaEntityCluster {
        final int[] seats;
        final long[] chunkKeys;
        final boolean isConflictComponent;

        VanillaEntityCluster(int[] seats, long[] chunkKeys, boolean isConflictComponent) {
            this.seats = seats;
            this.chunkKeys = chunkKeys;
            this.isConflictComponent = isConflictComponent;
        }
    }

    private record EntityClassFastMeta(boolean vanillaPackage, boolean compatTier,
                                       boolean compatBoss, String classKey, String laneKey) {
    }

    private static final ClassValue<EntityClassFastMeta> ENTITY_CLASS_META = new ClassValue<>() {
        @Override
        protected EntityClassFastMeta computeValue(Class<?> type) {
            String name = type.getName();
            boolean vanilla = name.startsWith("net.minecraft.");
            EntityAdmissionPolicy.Tier tier = EntityAdmissionPolicy.classifyClass(type);
            return new EntityClassFastMeta(
                vanilla,
                tier.isCompat(),
                tier == EntityAdmissionPolicy.Tier.COMPAT_BOSS,
                "cls:" + name,
                "lane:vanilla-mod-ai:" + type.getSimpleName());
        }
    };

    private static volatile BooleanSupplier MOB_DESPAWN_PROBE = () -> true;
    private static final ConcurrentHashMap<Long, PreparedWave> PREPARED_WAVES =
        new ConcurrentHashMap<>();

    private static final AtomicLong BATCH_WAVES = new AtomicLong();
    private static final AtomicLong BATCH_ENTITIES_PARALLEL = new AtomicLong();
    private static final AtomicLong BATCH_ENTITIES_SERIAL = new AtomicLong();

    private RegionEntityBatchRuntime() {
    }

    /** Installs a live NeoForge MobDespawnEvent listener probe (fail-closed default true). */
    public static void installMobDespawnProbe(BooleanSupplier probe) {
        MOB_DESPAWN_PROBE = probe == null ? () -> true : probe;
    }

    /** Returns true when any NeoForge mod listens to MobDespawnEvent. */
    public static boolean hasMobDespawnListeners() {
        return MOB_DESPAWN_PROBE.getAsBoolean();
    }

    private static final java.util.concurrent.CopyOnWriteArrayList<Consumer<String>> WORLD_EVICT_LISTENERS =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Registers a callback notified when {@link #evictWorld(ServerLevel)} clears a dimension. */
    public static void registerWorldEvictListener(Consumer<String> listener) {
        if (listener != null) {
            WORLD_EVICT_LISTENERS.addIfAbsent(listener);
        }
    }

    /** Drops any pending prepared wave and per-world spatial caches for an unloaded dimension. */
    public static void evictWorld(ServerLevel level) {
        if (level != null) {
            String worldId = level.dimension().location().toString();
            RegionTickDagRuntime.evictWorld(worldId);
            RegionBudgetScheduler.evictWorld(worldId);
            io.izzel.arclight.common.prts.kernel.domain.region.MacroRegionResidentIndex.evictWorld(worldId);
            MacroRegionEntitySlice.clearWorld(worldId);
            for (int i = 0, n = WORLD_EVICT_LISTENERS.size(); i < n; i++) {
                WORLD_EVICT_LISTENERS.get(i).accept(worldId);
            }
        }
        if ((Object) level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge b) {
            PREPARED_WAVES.remove(b.prts$worldIncarnation());
        }
    }

    /** Returns true if an off-host parallel entity wave is ready to flush for this world tick. */
    public static boolean hasPreparedWave(ServerLevel level) {
        if (!((Object) level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge b)) {
            return false;
        }
        PreparedWave wave = PREPARED_WAVES.get(b.prts$worldIncarnation());
        return wave != null && wave.serverTick == level.getServer().getTickCount();
    }

    /** Returns true when this world tick should execute on the region-batched entity wave instead
     * of the per-entity single-row owner phase. */
    public static boolean canHandle(ServerLevel level, EntityTickList tickList) {
        if (!KernelSettings.entityParallel() || level == null
            || !(tickList instanceof ServerThreadOwnerPhase.EntityTickListSnapshot snap)) {
            return false;
        }
        if (snap.prts$snapshotArray().length < MIN_BATCH_ENTITIES) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return false;
        }
        return ServerThreadOwnerPhase.isFastRegionBatchSafe(level);
    }

    /** Runs classification and parallel entity bodies off-host inside MultiWorldTickRuntime so all
     * active dimensions overlap both pre-tick and entity phases, stashing side effects and serial
     * fallbacks for deterministic server-thread flush inside ServerLevel.tick(). */
    public static boolean prepareOffHostWave(ServerLevel level, EntityTickList tickList,
                                             Predicate<Entity> shouldDiscard, int serverTick) {
        if (!((Object) level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb)) {
            return false;
        }
        if (!canHandle(level, tickList) || !ServerThreadOwnerPhase.isSoloPreListener()) {
            return false;
        }
        PreparedWave wave = buildAndRunParallel(level, tickList, shouldDiscard, serverTick, false, null);
        if (wave == null) {
            return false;
        }
        PREPARED_WAVES.put(wb.prts$worldIncarnation(), wave);
        return true;
    }

    /** Flushes a pre-computed off-host entity wave on the primary server thread in ascending seat
     * order, then executes serial entities through vanillaTickAction. */
    public static boolean finishPreparedWave(ServerLevel level, Consumer<Entity> vanillaTickAction) {
        if (!((Object) level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb)) {
            return false;
        }
        PreparedWave wave = PREPARED_WAVES.remove(wb.prts$worldIncarnation());
        if (wave == null || wave.serverTick != level.getServer().getTickCount()) {
            return false;
        }
        flushWaveOnServerThread(wave, vanillaTickAction);
        return true;
    }

    /** Executes a world's entity tick pass: classifies eligible active entities in parallel, builds
     * K1/K2/K4/POI conflict components via {@link NativeWritePartitioner}, runs all eligible entity
     * bodies concurrently on {@link WorkerPool} while the server thread services host read/event
     * channels, flushes deferred side effects in ascending seat order, and ticks remaining serial
     * entities through {@code vanillaTickAction}. */
    public static boolean runEntityTickWave(ServerLevel level, EntityTickList tickList,
                                            Predicate<Entity> shouldDiscard,
                                            Consumer<Entity> vanillaTickAction) {
        PreparedWave wave = buildAndRunParallel(level, tickList, shouldDiscard,
            level.getServer().getTickCount(), true, vanillaTickAction);
        if (wave == null) {
            return false;
        }
        flushWaveOnServerThread(wave, vanillaTickAction);
        return true;
    }

    private static final class ClassifyCache {
        final long[] keys = new long[4096];
        final int[] gens = new int[4096];
        final byte[] states = new byte[4096];
    }

    private static final ThreadLocal<ClassifyCache> CLASSIFY_CACHE = ThreadLocal.withInitial(ClassifyCache::new);
    private static final AtomicInteger CLASSIFY_GEN = new AtomicInteger(1);

    private static PreparedWave buildAndRunParallel(ServerLevel level, EntityTickList tickList,
                                                    Predicate<Entity> shouldDiscard,
                                                    int serverTick, boolean onHostThread,
                                                    Consumer<Entity> vanillaTickAction) {
        if (!(tickList instanceof ServerThreadOwnerPhase.EntityTickListSnapshot snap)) {
            return null;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return null;
        }
        Entity[] snapshot = snap.prts$snapshotArray();
        long entityListEpoch = snap.prts$mutationEpoch();
        int total = snapshot.length;
        if (total < MIN_BATCH_ENTITIES) {
            return null;
        }
        String residentWorldId = level.dimension().location().toString();
        RegionTopology.MacroRegionSnapshot residentTopo = RegionTopologyWiring.snapshot(residentWorldId);
        io.izzel.arclight.common.prts.kernel.domain.region.MacroRegionResidentIndex.EntityBucketSnapshot
            residentBuckets = (residentTopo != null && residentTopo.regionCount() >= 2)
                ? io.izzel.arclight.common.prts.kernel.domain.region.MacroRegionResidentIndex.resolveEntities(
                    residentWorldId, residentTopo, snapshot, total, entityListEpoch)
                : null;

        var tickRate = level.tickRateManager();
        var distanceManager = level.getChunkSource().chunkMap.getDistanceManager();
        boolean activationCheck = io.izzel.arclight.i18n.ArclightConfig.spec()
            .getOptimization().useActivationAndTrackingRange();
        boolean fastParallelDespawn = !hasMobDespawnListeners()
            && level.getDifficulty() != Difficulty.PEACEFUL;
        boolean soloPre = ServerThreadOwnerPhase.isSoloPreListener();
        boolean soloPost = ServerThreadOwnerPhase.isSoloPostListener();
        if ((!fastParallelDespawn || !soloPre) && !onHostThread) {
            // When MobDespawnEvent or external EntityTickEvent.Pre listeners exist, those hooks
            // must execute on the primary server thread before parallel entity bodies launch.
            return null;
        }
        if ((!soloPre || !soloPost) && !ServerThreadOwnerPhase.hasPreAndPostDispatchers()) {
            return null;
        }

        boolean segmentsAdmitted = ServerThreadOwnerPhase.areRegionBatchSegmentsAdmitted();
        boolean tickInactiveVillagers = ((Object) level instanceof WorldBridge wb)
            && wb.bridge$spigotConfig() != null && wb.bridge$spigotConfig().tickInactiveVillagers;
        var kernelModule = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry owners =
            kernelModule == null ? null : kernelModule.owners();
        ServerThreadOwnerPhase.IsolatedEntityFilter isolatedFilter =
            ServerThreadOwnerPhase.isolatedEntityFilterFor(owners, residentWorldId);
        long isolatedWorldEpoch = (isolatedFilter.hasEntries() && kernelModule != null)
            ? kernelModule.guard().worldEpochs().epochOf(residentWorldId) : 0L;

        // 0 = skip / handled inline inactive, 1 = parallel eligible, 2 = serial on Server thread,
        // 3 = parallel eligible + reset Mob.noActionTime=0 on worker (fast checkDespawn),
        // 4 = inactive Villager brain tick dispatched onto the parallel worker wave
        byte[] decision = new byte[total];
        int maxSlots = Math.min(24, pool.count());
        int[] parallelCounts = new int[maxSlots];
        int[] serialCounts = new int[maxSlots];
        int[] inactiveParallelCounts = new int[maxSlots];
        int gen = CLASSIFY_GEN.incrementAndGet();
        if (gen == 0) {
            gen = CLASSIFY_GEN.incrementAndGet();
        }
        final int waveGen = gen;

        int usedSlots = pool.parallelForIndexed(total, 256, maxSlots, (slot, from, to) -> {
            ClassifyCache cc = CLASSIFY_CACHE.get();
            long[] cacheKeys = cc.keys;
            int[] cacheGens = cc.gens;
            byte[] cacheState = cc.states;
            int pCnt = 0;
            int sCnt = 0;
            int iCnt = 0;
            for (int i = from; i < to; i++) {
                Entity e = snapshot[i];
                if (e == null || e.isRemoved()) {
                    continue;
                }
                if (isolatedFilter.hasEntries()
                    && isolatedFilter.matches(owners, residentWorldId, isolatedWorldEpoch, e)) {
                    continue;
                }
                if (shouldDiscard.test(e)) {
                    decision[i] = 2;
                    sCnt++;
                    continue;
                }
                if (tickRate.isEntityFrozen(e)) {
                    continue;
                }
                long ck = e.chunkPosition().toLong();
                int idx = (int) ((ck * 0x9E3779B97F4A7C15L) >>> 52);
                boolean inRange;
                if (cacheGens[idx] == waveGen && cacheKeys[idx] == ck) {
                    inRange = cacheState[idx] == 1;
                } else {
                    inRange = distanceManager.inEntityTickingRange(ck);
                    cacheKeys[idx] = ck;
                    cacheGens[idx] = waveGen;
                    cacheState[idx] = (byte) (inRange ? 1 : 2);
                }
                if (!inRange) {
                    continue;
                }
                if (segmentsAdmitted && isBaseParallelEligible(e)) {
                    boolean active = !activationCheck || ActivationRange.checkIfActive(e);
                    if (active) {
                        if (fastParallelDespawn && e instanceof Mob mob) {
                            byte despawnDecision = classifyFastMobDespawn(level, mob);
                            if (despawnDecision == 2) {
                                decision[i] = 2;
                                sCnt++;
                            } else {
                                decision[i] = despawnDecision;
                                pCnt++;
                            }
                        } else {
                            decision[i] = 1;
                            pCnt++;
                        }
                    } else if (fastParallelDespawn && isFastParallelInactive(e)) {
                        if (e instanceof Mob mob) {
                            byte despawnDecision = classifyFastMobDespawn(level, mob);
                            if (despawnDecision == 2) {
                                decision[i] = 2;
                                sCnt++;
                                continue;
                            }
                            if (despawnDecision == 3) {
                                mob.setNoActionTime(0);
                            }
                        }
                        e.tickCount++;
                        if (((EntityBridge) e).bridge$forge$canUpdate()) {
                            ((io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange) e)
                                .bridge$inactiveTick();
                        }
                        iCnt++;
                    } else if (tickInactiveVillagers && e.getClass() == Villager.class
                        && ((Villager) e).isEffectiveAi()) {
                        decision[i] = 4;
                        pCnt++;
                    } else {
                        decision[i] = 2;
                        sCnt++;
                    }
                } else {
                    decision[i] = 2;
                    sCnt++;
                }
            }
            parallelCounts[slot] += pCnt;
            serialCounts[slot] += sCnt;
            inactiveParallelCounts[slot] += iCnt;
        });

        int parallelTotal = 0;
        int serialTotal = 0;
        int inactiveParallelTotal = 0;
        for (int s = 0; s < usedSlots; s++) {
            parallelTotal += parallelCounts[s];
            serialTotal += serialCounts[s];
            inactiveParallelTotal += inactiveParallelCounts[s];
        }

        boolean hostPreNeeded = !soloPre && ServerThreadOwnerPhase.hasHostPreListeners();
        boolean workerPreNeeded = !soloPre && ServerThreadOwnerPhase.hasWorkerPreDispatcher();
        Entity[] parallelArr = new Entity[parallelTotal];
        byte[] parallelRegionOf = residentBuckets != null ? new byte[parallelTotal] : null;
        boolean[] resetNoAction = fastParallelDespawn ? new boolean[parallelTotal] : null;
        boolean[] inactiveTickFlags = null;
        Entity[] serialArr = new Entity[serialTotal];
        String worldIdForBudget = level.dimension().location().toString();
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap vanillaMobSectorTotals = null;
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap vanillaMobSectorCursor = null;
        if (parallelTotal >= 48
                && RegionBudgetScheduler.isSlicingLatched(worldIdForBudget, RegionBudgetScheduler.DOMAIN_ENTITY)
                && RegionBudgetScheduler.globalTickWallEwmaNanos() > 50_000_000L) {
            vanillaMobSectorTotals = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(16);
            for (int i = 0; i < total; i++) {
                byte d = decision[i];
                if (d == 1 || d == 3) {
                    Entity e = snapshot[i];
                    if (isVanillaBudgetSliceableMob(e)) {
                        long sk = RegionBudgetScheduler.sectorKeyOfChunk(
                            ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4));
                        vanillaMobSectorTotals.addTo(sk, 1);
                    }
                }
            }
            boolean anyOverloaded = false;
            var vit = vanillaMobSectorTotals.long2IntEntrySet().fastIterator();
            while (vit.hasNext()) {
                if (vit.next().getIntValue() >= 48) {
                    anyOverloaded = true;
                    break;
                }
            }
            if (anyOverloaded) {
                vanillaMobSectorCursor = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(16);
            } else {
                vanillaMobSectorTotals = null;
            }
        }
        int pOut = 0;
        int activeParallelOut = 0;
        int sOut = 0;
        for (int i = 0; i < total; i++) {
            byte d = decision[i];
            if (d == 1 || d == 3) {
                Entity e = snapshot[i];
                if (vanillaMobSectorTotals != null && isVanillaBudgetSliceableMob(e)) {
                    long sk = RegionBudgetScheduler.sectorKeyOfChunk(
                        ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4));
                    int sectorCount = vanillaMobSectorTotals.get(sk);
                    if (sectorCount >= 48) {
                        int idxInSector = vanillaMobSectorCursor.addTo(sk, 1);
                        if (!RegionBudgetScheduler.shouldAdmitVanillaEntityInOverloadedSector(
                                worldIdForBudget, serverTick, sk, sectorCount, idxInSector)) {
                            continue;
                        }
                    }
                }
                if (!fastParallelDespawn) {
                    e.checkDespawn();
                    if (e.isRemoved()) {
                        continue;
                    }
                } else if (d == 3 && hostPreNeeded && e instanceof Mob mob) {
                    mob.setNoActionTime(0);
                }
                if (hostPreNeeded) {
                    e.setOldPosAndRot();
                    e.tickCount++;
                    if (!ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPreAllowed(e) || e.isRemoved()) {
                        continue;
                    }
                    if (e.isPassenger() || e.isVehicle()) {
                        if (!workerPreNeeded || ServerThreadOwnerPhase.dispatchWorkerPreAllowed(e)) {
                            if (!e.isRemoved()) {
                                e.tick();
                                if (!soloPost && !e.isRemoved()) {
                                    ServerThreadOwnerPhase.dispatchRegionBatchPost(e);
                                }
                            }
                        }
                        continue;
                    }
                } else if (d == 3) {
                    resetNoAction[pOut] = true;
                }
                if (parallelRegionOf != null) {
                    parallelRegionOf[pOut] = (byte) residentBuckets.regionOf(i);
                }
                parallelArr[pOut++] = e;
                activeParallelOut++;
            } else if (d == 4) {
                Entity e = snapshot[i];
                if (!fastParallelDespawn) {
                    e.checkDespawn();
                    if (e.isRemoved()) {
                        continue;
                    }
                }
                if (inactiveTickFlags == null) {
                    inactiveTickFlags = new boolean[parallelTotal];
                }
                inactiveTickFlags[pOut] = true;
                if (parallelRegionOf != null) {
                    parallelRegionOf[pOut] = (byte) residentBuckets.regionOf(i);
                }
                parallelArr[pOut++] = e;
            } else if (d == 2) {
                serialArr[sOut++] = snapshot[i];
            }
        }

        OwnerWorkerSideEffects[] sideEffects = null;
        AtomicLongArray fxBits = null;
        AtomicBoolean anyPortal = null;
        AtomicBoolean anyFailure = null;
        Throwable[] failures = null;
        boolean[] workerPostRan = null;
        boolean[] workerPreCanceled = null;
        ModTopologyRuleRegistry.Resolution[] preResolvedSerial = null;
        UnifiedModLaunch unifiedModLaunch = null;
        if (pOut > 0) {
            sideEffects = new OwnerWorkerSideEffects[pOut];
            fxBits = new AtomicLongArray((pOut + 63) >>> 6);
            anyPortal = new AtomicBoolean();
            anyFailure = new AtomicBoolean();
            failures = new Throwable[pOut];
            workerPostRan = new boolean[pOut];
            workerPreCanceled = workerPreNeeded ? new boolean[pOut] : null;
            Runnable hostOverlapPrep = null;
            int disjointVanillaCount = pOut;
            if (onHostThread && sOut >= 2 && KernelSettings.modParallelFast()
                    && ((soloPre && soloPost) || ServerThreadOwnerPhase.hasPreAndPostDispatchers())) {
                unifiedModLaunch = prepareUnifiedModLaunch(level, pool, activationCheck,
                    shouldDiscard, serialArr, sOut, soloPre, hostPreNeeded, workerPreNeeded, soloPost);
                if (unifiedModLaunch != null) {
                    disjointVanillaCount = partitionDisjointVanilla(parallelArr, parallelRegionOf,
                        resetNoAction, inactiveTickFlags, pOut,
                        unifiedModLaunch.preparedModWave, unifiedModLaunch.preparedLaneWave);
                }
            }
            if (unifiedModLaunch == null && onHostThread && sOut >= 2 && KernelSettings.modParallelFast()) {
                final ModTopologyRuleRegistry.Resolution[] resolvedBuf =
                    new ModTopologyRuleRegistry.Resolution[sOut];
                final String wId = level.dimension().location().toString();
                final int serialN = sOut;
                final MinecraftServer srv = level.getServer();
                preResolvedSerial = resolvedBuf;
                hostOverlapPrep = () -> {
                    for (int i = 0; i < serialN; i++) {
                        Entity e = serialArr[i];
                        if (e != null && !e.isRemoved()) {
                            resolvedBuf[i] = tryResolveModParallelEntity(shouldDiscard, wId, e);
                        }
                        if ((i & 15) == 15) {
                            OwnerReadDemand.service();
                            OwnerHostEventDispatch.service();
                            ServerThreadOwnerPhase.drainWorkerSupportQueue(srv);
                        }
                    }
                };
            }
            RegionTickDagRuntime.PreLaunchedBeDag waveBeDag = null;
            MacroRegionParTracker waveParTracker = null;
            if (unifiedModLaunch != null) {
                it.unimi.dsi.fastutil.longs.LongOpenHashSet parChunks =
                    collectEntityChunks(parallelArr, pOut, unifiedModLaunch.modEntities);
                it.unimi.dsi.fastutil.longs.LongOpenHashSet hostChunks =
                    collectEntityChunks(null, 0, unifiedModLaunch.remainingHostSerial);
                Runnable serialOverlapWork = null;
                if (vanillaTickAction != null && unifiedModLaunch.remainingHostSerial != null
                        && !unifiedModLaunch.remainingHostSerial.isEmpty()) {
                    List<Entity> hostList = unifiedModLaunch.remainingHostSerial;
                    List<Entity> disjointHost = null;
                    List<Entity> deferredHost = null;
                    for (int i = 0, hn = hostList.size(); i < hn; i++) {
                        Entity he = hostList.get(i);
                        if (he == null || he.isRemoved()) {
                            continue;
                        }
                        if (he instanceof net.minecraft.server.level.ServerPlayer) {
                            if (deferredHost == null) {
                                deferredHost = new ArrayList<>(8);
                            }
                            deferredHost.add(he);
                            continue;
                        }
                        long ck = ChunkPos.asLong(he.getBlockX() >> 4, he.getBlockZ() >> 4);
                        if (!chunkSetWithinRadius(parChunks, ck, 2)) {
                            if (disjointHost == null) {
                                disjointHost = new ArrayList<>(8);
                            }
                            disjointHost.add(he);
                        } else {
                            if (deferredHost == null) {
                                deferredHost = new ArrayList<>(8);
                            }
                            deferredHost.add(he);
                        }
                    }
                    if (disjointHost != null && !disjointHost.isEmpty()) {
                        final List<Entity> overlapList = disjointHost;
                        final List<Entity> deferredRef = deferredHost;
                        final String overlapWorldId = level.dimension().location().toString();
                        final MinecraftServer srv = level.getServer();
                        final long overlapTickSeq = serverTick;
                        serialOverlapWork = () -> {
                            boolean hostBudget = RegionBudgetScheduler.isGlobalPressureLatched(overlapWorldId);
                            int ran = 0;
                            for (int i = 0, on = overlapList.size(); i < on; i++) {
                                Entity he = overlapList.get(i);
                                if (!he.isRemoved()) {
                                    if (runHostSerialEntityWithBudget(overlapWorldId, overlapTickSeq, hostBudget, he, vanillaTickAction)) {
                                        ran++;
                                    }
                                }
                                if ((i & 1) == 1) {
                                    OwnerReadDemand.service();
                                    OwnerHostEventDispatch.service();
                                    ServerThreadOwnerPhase.drainWorkerSupportQueue(srv);
                                }
                            }
                            if (ran > 0) {
                                BATCH_ENTITIES_SERIAL.addAndGet(ran);
                            }
                            releaseCompletedHostOverlapMacroRegions(overlapWorldId, overlapList, deferredRef);
                        };
                        unifiedModLaunch.remainingHostSerial = deferredHost;
                    }
                }
                String dagWorldId = level.dimension().location().toString();
                final UnifiedModLaunch modLaunch = unifiedModLaunch;
                final ModTopologyWaveRuntime.PreparedWave preparedModWave = modLaunch.preparedModWave;
                final ModTopologyWaveRuntime.PreparedWave preparedLaneWave = modLaunch.preparedLaneWave;
                final long entityBudgetTickSeq = modLaunch.budgetTickSeq;
                boolean hostPostBlocksEarlyBe = !soloPost && ServerThreadOwnerPhase.hasHostPostListeners();
                boolean useUnifiedEntityDag = unifiedEntityDagEnabled() && pOut > 0
                    && (preparedModWave != null || preparedLaneWave != null);

                MacroRegionParTracker parTracker = useUnifiedEntityDag
                    ? MacroRegionParTracker.createForUnifiedDag(
                        dagWorldId, parallelArr, pOut, preparedModWave, preparedLaneWave,
                        residentTopo, parallelRegionOf, hostPostBlocksEarlyBe)
                    : MacroRegionParTracker.create(
                        dagWorldId, parallelArr, pOut, unifiedModLaunch.modEntities,
                        residentTopo, parallelRegionOf);
                waveParTracker = parTracker;
                if (modLaunch.runState != null) {
                    modLaunch.runState.parTracker = parTracker;
                }
                OwnerReadDemand.enterWaveDeferral();
                final RegionTickDagRuntime.PreLaunchedBeDag[] preBeDagRef =
                    new RegionTickDagRuntime.PreLaunchedBeDag[1];
                final ModTopologyWaveRuntime.ActiveWave[] modActiveRef =
                    new ModTopologyWaveRuntime.ActiveWave[1];
                java.util.concurrent.CompletableFuture<RegionTickDagRuntime.PreLaunchedBeDag> preBeDagFuture = null;
                try {
                    boolean ranUnifiedDag = false;
                    if (useUnifiedEntityDag) {
                        preBeDagFuture = RegionTickDagRuntime.beginEntityToBeDagAsync(
                            pool, level, dagWorldId, parChunks, hostChunks, dag -> {
                                preBeDagRef[0] = dag;
                                if (parTracker != null && dag != null) {
                                    parTracker.attachDag(dag);
                                }
                            });
                        NativeWritePartitioner.Partition partition =
                            NativeWritePartitioner.partitionEntities(level, parallelArr, pOut, pool);
                        VanillaEntityCluster[] clusters = buildVanillaEntityClusters(parallelArr, pOut, partition);
                        long[][] clusterChunks = new long[clusters.length][];
                        for (int ci = 0; ci < clusters.length; ci++) {
                            clusterChunks[ci] = clusters[ci].chunkKeys;
                        }
                        final boolean[] cInactive = inactiveTickFlags;
                        final OwnerWorkerSideEffects[] cSideEffects = sideEffects;
                        final AtomicLongArray cFxBits = fxBits;
                        final AtomicBoolean cAnyPortal = anyPortal;
                        final AtomicBoolean cAnyFailure = anyFailure;
                        final Throwable[] cFailures = failures;
                        final boolean[] cWorkerPostRan = workerPostRan;
                        final boolean[] cWorkerPreCanceled = workerPreCanceled;
                        ModTopologyWaveRuntime.UnifiedEntityClusterCallbacks clusterCallbacks =
                            new ModTopologyWaveRuntime.UnifiedEntityClusterCallbacks() {
                                @Override
                                public void runCluster(int clusterIdx) {
                                    executeVanillaEntityClusterOnWorker(level, dagWorldId, parallelArr,
                                        resetNoAction, cInactive, hostPreNeeded, workerPreNeeded,
                                        soloPost, partition, clusters[clusterIdx], cSideEffects, cFxBits,
                                        cAnyPortal, cAnyFailure, cFailures, cWorkerPostRan, cWorkerPreCanceled,
                                        parTracker);
                                }

                                @Override
                                public void onModIslandComplete(boolean isLane, int islandIdx,
                                                                boolean hasPendingHostFlush) {
                                    if (parTracker != null) {
                                        parTracker.onModIslandComplete(isLane, islandIdx, hasPendingHostFlush);
                                    }
                                }
                            };
                        ModTopologyWaveRuntime.ActiveWave unified =
                            ModTopologyWaveRuntime.launchUnifiedEntityDagAsync(
                                pool, level, preparedModWave, preparedLaneWave, false, null, null,
                                entityBudgetTickSeq, clusters.length, clusterChunks, clusterCallbacks);
                        if (unified != null) {
                            ranUnifiedDag = true;
                            modActiveRef[0] = unified;
                            modLaunch.activeWave = unified;
                            if (serialOverlapWork != null) {
                                serialOverlapWork.run();
                                serialOverlapWork = null;
                            }
                            java.util.function.BooleanSupplier preBeStealer =
                                WorkerPool.hostStealParallelWorkEnabled()
                                    ? () -> preBeDagRef[0] != null && preBeDagRef[0].tryStealTailOnHost()
                                    : null;
                            // Awaits ALL Mod, Lane, and VanillaEntityCluster nodes until workers are
                            // 100% quiescent, draining any deferred L1_LANE tasks, and ONLY then runs
                            // ModWaveScope.flushOnHost on the server thread.
                            unified.awaitAndFinishOnHost(preBeStealer);
                            waveBeDag = awaitPreLaunchedBeDag(preBeDagFuture, preBeDagRef);
                        }
                    }
                    if (!ranUnifiedDag) {
                        if (preBeDagFuture == null && preBeDagRef[0] == null) {
                            preBeDagFuture = RegionTickDagRuntime.beginEntityToBeDagAsync(
                                pool, level, dagWorldId, parChunks, hostChunks, dag -> {
                                    preBeDagRef[0] = dag;
                                    if (parTracker != null && dag != null) {
                                        parTracker.attachDag(dag);
                                    }
                                });
                        }
                        Runnable launchMod = () -> {
                            if (preparedModWave != null || preparedLaneWave != null) {
                                modActiveRef[0] = ModTopologyWaveRuntime.launchUnifiedWavesAsync(
                                    pool, level, ModDomain.Kind.ENTITY, preparedModWave, preparedLaneWave,
                                    false, null, entityBudgetTickSeq);
                                modLaunch.activeWave = modActiveRef[0];
                            }
                        };
                        AsyncVanillaWaveHandle disjointHandle = null;
                        if (disjointVanillaCount > 0) {
                            disjointHandle = launchParallelWaveAsync(level, parallelArr, resetNoAction,
                                inactiveTickFlags, 0, disjointVanillaCount, pool, hostPreNeeded,
                                workerPreNeeded, soloPost, sideEffects, fxBits, anyPortal, anyFailure,
                                failures, workerPostRan, workerPreCanceled, parTracker);
                        }
                        launchMod.run();
                        if (serialOverlapWork != null) {
                            serialOverlapWork.run();
                            serialOverlapWork = null;
                        }
                        if (disjointHandle != null) {
                            disjointHandle.await(modActiveRef, preBeDagRef);
                        }
                        java.util.function.BooleanSupplier preBeStealer =
                            WorkerPool.hostStealParallelWorkEnabled()
                                ? () -> preBeDagRef[0] != null && preBeDagRef[0].tryStealTailOnHost()
                                : null;
                        if (modActiveRef[0] != null) {
                            modActiveRef[0].awaitAndFinishOnHost(preBeStealer);
                        } else {
                            if (preparedModWave != null) {
                                ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                                    preparedModWave, null, null, entityBudgetTickSeq);
                            }
                            if (preparedLaneWave != null) {
                                ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                                    preparedLaneWave, null, null, entityBudgetTickSeq);
                            }
                        }
                        if (parTracker != null) {
                            parTracker.onModEntitiesComplete();
                        }
                        if (disjointVanillaCount < pOut) {
                            executeParallelWave(level, parallelArr, resetNoAction, inactiveTickFlags,
                                disjointVanillaCount, pOut - disjointVanillaCount, pool, true,
                                hostPreNeeded, workerPreNeeded, soloPost, sideEffects, fxBits, anyPortal,
                                anyFailure, failures, workerPostRan, workerPreCanceled, null, null,
                                null, preBeDagRef, parTracker, false);
                        }
                        waveBeDag = awaitPreLaunchedBeDag(preBeDagFuture, preBeDagRef);
                    }
                } finally {
                    if (preBeDagFuture != null && !preBeDagFuture.isDone()) {
                        awaitPreLaunchedBeDag(preBeDagFuture, preBeDagRef);
                    }
                    OwnerReadDemand.exitWaveDeferral();
                }
            } else {
                RegionTickDagRuntime.PreLaunchedBeDag preBeDag = null;
                MacroRegionParTracker parTracker = null;
                java.util.concurrent.CompletableFuture<RegionTickDagRuntime.PreLaunchedBeDag> preBeDagFuture = null;
                final RegionTickDagRuntime.PreLaunchedBeDag[] preBeDagRef =
                    new RegionTickDagRuntime.PreLaunchedBeDag[1];
                if (onHostThread && RegionTickDagRuntime.enabled()) {
                    String dagWorldId = level.dimension().location().toString();
                    it.unimi.dsi.fastutil.longs.LongOpenHashSet parChunks =
                        collectEntityChunks(parallelArr, pOut, null);
                    it.unimi.dsi.fastutil.longs.LongOpenHashSet hostChunks =
                        collectEntityChunks(serialArr, sOut, null);
                    final MacroRegionParTracker tracker = MacroRegionParTracker.create(
                        dagWorldId, parallelArr, pOut, null, residentTopo, parallelRegionOf);
                    parTracker = tracker;
                    waveParTracker = tracker;
                    preBeDagFuture = RegionTickDagRuntime.beginEntityToBeDagAsync(
                        pool, level, dagWorldId, parChunks, hostChunks, dag -> {
                            preBeDagRef[0] = dag;
                            if (tracker != null && dag != null) {
                                tracker.attachDag(dag);
                            }
                        });
                }
                try {
                    executeParallelWave(level, parallelArr, resetNoAction, inactiveTickFlags, 0, pOut,
                        pool, onHostThread, hostPreNeeded, workerPreNeeded, soloPost, sideEffects, fxBits,
                        anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
                        hostOverlapPrep, null, null, preBeDagRef, parTracker, true);
                    preBeDag = awaitPreLaunchedBeDag(preBeDagFuture, preBeDagRef);
                } finally {
                    if (preBeDagFuture != null && !preBeDagFuture.isDone()) {
                        awaitPreLaunchedBeDag(preBeDagFuture, preBeDagRef);
                    }
                }
                waveBeDag = preBeDag;
            }
            if (waveBeDag != null && !onHostThread) {
                waveBeDag.releaseTierBAfterParallelEntities();
                waveBeDag = null;
            }
            RegionTopology.MacroRegionSnapshot waveSnap = waveParTracker != null
                ? waveParTracker.snapshot : residentTopo;
            byte[] waveRegions = waveParTracker != null ? waveParTracker.entityRegion : parallelRegionOf;
            long waveBorderMask = waveParTracker != null
                ? (waveParTracker.borderProtectedMask | waveParTracker.modRegionMask) : 0L;
            int waveMacroCount = waveParTracker != null
                ? waveParTracker.macroCount
                : (residentTopo != null ? Math.min(residentTopo.regionCount(), 64) : 0);
            return buildPreparedWaveWithDag(level, serverTick, activationCheck, shouldDiscard,
                parallelArr, inactiveTickFlags, pOut, activeParallelOut, inactiveParallelTotal,
                sideEffects, fxBits, anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
                serialArr, sOut, preResolvedSerial, unifiedModLaunch, soloPre, !hostPreNeeded, soloPost,
                onHostThread, waveBeDag, waveSnap, waveRegions, waveBorderMask, waveMacroCount);
        }
        return buildPreparedWaveWithDag(level, serverTick, activationCheck, shouldDiscard,
            parallelArr, inactiveTickFlags, pOut, activeParallelOut, inactiveParallelTotal,
            sideEffects, fxBits, anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
            serialArr, sOut, preResolvedSerial, unifiedModLaunch, soloPre, !hostPreNeeded, soloPost,
            onHostThread, null, residentTopo, parallelRegionOf, 0L,
            residentTopo != null ? Math.min(residentTopo.regionCount(), 64) : 0);
    }

    private static PreparedWave buildPreparedWaveWithDag(
            ServerLevel level, int serverTick, boolean activationCheck,
            Predicate<Entity> shouldDiscard, Entity[] parallelArr,
            boolean[] inactiveTickFlags, int pOut, int activeParallelOut, int inactiveParallelTotal,
            OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
            AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] failures,
            boolean[] workerPostRan, boolean[] workerPreCanceled,
            Entity[] serialArr, int sOut, ModTopologyRuleRegistry.Resolution[] preResolvedSerial,
            UnifiedModLaunch unifiedModLaunch, boolean soloPre, boolean hostPreSkipped,
            boolean soloPost, boolean onHostThread,
            RegionTickDagRuntime.PreLaunchedBeDag waveBeDag,
            RegionTopology.MacroRegionSnapshot macroRegionSnapshot,
            byte[] parallelRegionOf, long borderProtectedMask, int macroRegionCount) {
        io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
            preparedPlayerWave = null;
        if (!onHostThread && sOut >= 2
            && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .hasNeoForgePlayerTickPreListeners()
            && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .hasNeoForgePlayerTickPostListeners()) {
            boolean foodListeners = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .hasFoodOrRegainListeners();
            List<net.minecraft.server.level.ServerPlayer> parallelPlayers = null;
            boolean[] selectedPlayer = null;
            for (int i = 0; i < sOut; i++) {
                Entity e = serialArr[i];
                if (e instanceof net.minecraft.server.level.ServerPlayer sp
                    && isParallelPlayerEntityTickEligible(sp, foodListeners)) {
                    if (parallelPlayers == null) {
                        parallelPlayers = new ArrayList<>(16);
                        selectedPlayer = new boolean[sOut];
                    }
                    parallelPlayers.add(sp);
                    selectedPlayer[i] = true;
                }
            }
            if (parallelPlayers != null && parallelPlayers.size() >= 2
                && io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasDisjointPlayerClusters(parallelPlayers)) {
                preparedPlayerWave = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .prepareParallelPlayerEntityTicks(parallelPlayers);
                if (preparedPlayerWave != null) {
                    int remOut = 0;
                    for (int i = 0; i < sOut; i++) {
                        if (!selectedPlayer[i]) {
                            serialArr[remOut++] = serialArr[i];
                        }
                    }
                    sOut = remOut;
                }
            }
        }
        return new PreparedWave(level, serverTick, activationCheck, shouldDiscard,
            parallelArr, inactiveTickFlags, pOut, activeParallelOut, inactiveParallelTotal,
            sideEffects, fxBits, anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
            serialArr, sOut, preResolvedSerial, unifiedModLaunch, soloPre, hostPreSkipped, soloPost,
            preparedPlayerWave, waveBeDag, macroRegionSnapshot, parallelRegionOf,
            borderProtectedMask, macroRegionCount);
    }

    /** Exact read-only classification matching vanilla Mob.checkDespawn() when difficulty != PEACEFUL
     * and MobDespawnEvent has 0 listeners. Returns 1 (no-op), 3 (reset noActionTime=0 on worker),
     * or 2 (must run full Mob.checkDespawn on Server thread). */
    private static byte classifyFastMobDespawn(ServerLevel level, Mob mob) {
        if (mob.isPersistenceRequired() || mob.requiresCustomPersistence()) {
            return 3;
        }
        MobCategory cat = mob.getType().getCategory();
        int despawnDist = cat.getDespawnDistance();
        Player nearest = level.getNearestPlayer(mob, (double) despawnDist);
        if (nearest == null) {
            return 2;
        }
        double distSq = nearest.distanceToSqr(mob);
        if (distSq > (double) (despawnDist * despawnDist)) {
            return 2;
        }
        int noDespawnDist = cat.getNoDespawnDistance();
        double noDespawnSq = (double) (noDespawnDist * noDespawnDist);
        if (distSq < noDespawnSq) {
            return 3;
        }
        if (mob.getNoActionTime() > 600 && distSq > noDespawnSq) {
            return ThreadLocalRandom.current().nextInt(800) == 0 ? (byte) 2 : (byte) 1;
        }
        return 1;
    }

    /** Commits pure region-local velocity pushes in parallel per macro-region via
     * {@link io.izzel.arclight.common.prts.kernel.domain.dag.MacroRegionPipelineDag} before
     * draining remaining host-bound effects on the primary server thread. */
    private static void flushRegionLocalEffectsPartitioned(PreparedWave wave, AtomicLongArray fxBits) {
        int pOut = wave.parallelCount;
        if (pOut < 64) {
            return;
        }
        String worldId = wave.level.dimension().location().toString();
        RegionTopology.MacroRegionSnapshot topo = wave.preBeDag != null && wave.preBeDag.macroRegionSnapshot() != null
            ? wave.preBeDag.macroRegionSnapshot()
            : RegionTopologyWiring.snapshot(worldId);
        if (topo == null || topo.regionCount() < 2) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        int macroCount = Math.min(topo.regionCount(), 64);
        @SuppressWarnings("unchecked")
        List<OwnerWorkerSideEffects>[] byRegion = null;
        int activeRegions = 0;
        int totalPushes = 0;
        for (int w = 0, wn = fxBits.length(); w < wn; w++) {
            long bits = fxBits.get(w);
            while (bits != 0L) {
                int bit = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                int idx = (w << 6) | bit;
                OwnerWorkerSideEffects fx = wave.sideEffects[idx];
                if (fx == null || fx.pushCount() == 0) {
                    continue;
                }
                Entity e = wave.parallelArr[idx];
                if (e == null || e.isRemoved()) {
                    continue;
                }
                int r = (wave.macroRegionSnapshot == topo && wave.parallelRegionOf != null && idx < wave.parallelRegionOf.length)
                    ? wave.parallelRegionOf[idx]
                    : topo.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
                if (r < 0 || r >= macroCount) {
                    continue;
                }
                if (byRegion == null) {
                    byRegion = new List[macroCount];
                }
                List<OwnerWorkerSideEffects> bucket = byRegion[r];
                if (bucket == null) {
                    bucket = new ArrayList<>(8);
                    byRegion[r] = bucket;
                    activeRegions++;
                }
                bucket.add(fx);
                totalPushes += fx.pushCount();
            }
        }
        if (activeRegions < 2 || totalPushes < 8 || byRegion == null) {
            return;
        }
        final List<OwnerWorkerSideEffects>[] finalByRegion = byRegion;
        int stageMask = 1 << io.izzel.arclight.common.prts.kernel.domain.dag.MacroRegionPipelineDag.Stage
            .PARTITIONED_COMMIT.index();
        var plan = io.izzel.arclight.common.prts.kernel.domain.dag.MacroRegionPipelineDag.buildPlan(
            macroCount, stageMask, null);
        io.izzel.arclight.common.prts.kernel.domain.dag.MacroRegionPipelineDag.notePartitionedCommit();
        io.izzel.arclight.common.prts.kernel.domain.dag.MacroRegionPipelineDag.execute(
            pool, plan, (regionId, stage) -> {
                List<OwnerWorkerSideEffects> bucket = finalByRegion[regionId];
                if (bucket == null) {
                    return;
                }
                for (int i = 0, n = bucket.size(); i < n; i++) {
                    bucket.get(i).flushRegionLocalOnWorker(topo, regionId);
                }
            }, true);
    }

    /** Settles host-bound side effects, post-tick events, and portals grouped by macro-region so
     * each unprotected region immediately calls {@code preBeDag.releaseMacroRegionParGate(r)} as
     * soon as its entities settle instead of waiting for all other macro-regions. */
    private static void flushParallelSettlementByMacroRegion(PreparedWave wave, AtomicLongArray fxBits) {
        int pOut = wave.parallelCount;
        int macroCount = Math.min(wave.preBeDag.macroRegionGateCount(), 64);
        byte[] regionOf = wave.parallelRegionOf;
        it.unimi.dsi.fastutil.ints.IntArrayList[] fxByRegion =
            new it.unimi.dsi.fastutil.ints.IntArrayList[macroCount];
        it.unimi.dsi.fastutil.ints.IntArrayList borderFx = null;
        for (int w = 0, wn = fxBits.length(); w < wn; w++) {
            long bits = fxBits.get(w);
            while (bits != 0L) {
                int bit = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                int idx = (w << 6) | bit;
                OwnerWorkerSideEffects fx = wave.sideEffects[idx];
                if (fx == null || !fx.hasHostOnlyEffects()) {
                    continue;
                }
                int r = idx < regionOf.length ? regionOf[idx] : -1;
                if (r >= 0 && r < macroCount) {
                    var list = fxByRegion[r];
                    if (list == null) {
                        list = new it.unimi.dsi.fastutil.ints.IntArrayList(8);
                        fxByRegion[r] = list;
                    }
                    list.add(idx);
                } else {
                    if (borderFx == null) {
                        borderFx = new it.unimi.dsi.fastutil.ints.IntArrayList(8);
                    }
                    borderFx.add(idx);
                }
            }
        }
        it.unimi.dsi.fastutil.ints.IntArrayList[] postByRegion = null;
        it.unimi.dsi.fastutil.ints.IntArrayList borderPost = null;
        boolean hostPostNeeded = false;
        if (wave.soloPost) {
            if (wave.activeParallelCount > 0) {
                ServerThreadOwnerPhase.recordRegionBatchPostCount(wave.activeParallelCount);
            }
        } else {
            hostPostNeeded = ServerThreadOwnerPhase.hasHostPostListeners();
            postByRegion = new it.unimi.dsi.fastutil.ints.IntArrayList[macroCount];
            boolean[] inactiveFlags = wave.inactiveTickFlags;
            boolean[] preCanceled = wave.workerPreCanceled;
            for (int i = 0; i < pOut; i++) {
                if (wave.failures[i] != null || (inactiveFlags != null && inactiveFlags[i])
                    || (preCanceled != null && preCanceled[i])) {
                    continue;
                }
                int r = i < regionOf.length ? regionOf[i] : -1;
                if (r >= 0 && r < macroCount) {
                    var list = postByRegion[r];
                    if (list == null) {
                        list = new it.unimi.dsi.fastutil.ints.IntArrayList(16);
                        postByRegion[r] = list;
                    }
                    list.add(i);
                } else {
                    if (borderPost == null) {
                        borderPost = new it.unimi.dsi.fastutil.ints.IntArrayList(8);
                    }
                    borderPost.add(i);
                }
            }
        }
        it.unimi.dsi.fastutil.ints.IntArrayList[] portalByRegion = null;
        it.unimi.dsi.fastutil.ints.IntArrayList borderPortal = null;
        if (wave.anyPortal.get()) {
            portalByRegion = new it.unimi.dsi.fastutil.ints.IntArrayList[macroCount];
            for (int i = 0; i < pOut; i++) {
                Entity e = wave.parallelArr[i];
                if (e.portalProcess == null || e.isRemoved()) {
                    continue;
                }
                int r = i < regionOf.length ? regionOf[i] : -1;
                if (r >= 0 && r < macroCount) {
                    var list = portalByRegion[r];
                    if (list == null) {
                        list = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                        portalByRegion[r] = list;
                    }
                    list.add(i);
                } else {
                    if (borderPortal == null) {
                        borderPortal = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                    }
                    borderPortal.add(i);
                }
            }
        }
        boolean[] ranWorkerPost = wave.workerPostRan;
        int skippedHost = 0;
        for (int r = 0; r < macroCount; r++) {
            var rFx = fxByRegion[r];
            if (rFx != null) {
                for (int k = 0, n = rFx.size(); k < n; k++) {
                    OwnerWorkerSideEffects fx = wave.sideEffects[rFx.getInt(k)];
                    if (fx != null) {
                        fx.flushOnServerThread();
                    }
                }
            }
            if (postByRegion != null) {
                var rPost = postByRegion[r];
                if (rPost != null) {
                    for (int k = 0, n = rPost.size(); k < n; k++) {
                        int idx = rPost.getInt(k);
                        Entity e = wave.parallelArr[idx];
                        if (!e.isRemoved()) {
                            if (ranWorkerPost != null && ranWorkerPost[idx]) {
                                if (hostPostNeeded) {
                                    ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPost(e);
                                } else {
                                    skippedHost++;
                                }
                            } else {
                                ServerThreadOwnerPhase.dispatchRegionBatchPost(e);
                            }
                        }
                    }
                }
            }
            if (portalByRegion != null) {
                var rPortal = portalByRegion[r];
                if (rPortal != null) {
                    for (int k = 0, n = rPortal.size(); k < n; k++) {
                        Entity e = wave.parallelArr[rPortal.getInt(k)];
                        if (e.portalProcess != null && !e.isRemoved()) {
                            ((EntityBridge) e).bridge$postTick();
                        }
                    }
                }
            }
            if ((wave.borderProtectedMask & (1L << r)) == 0L) {
                wave.preBeDag.releaseMacroRegionParGate(r);
            }
        }
        if (borderFx != null) {
            for (int k = 0, n = borderFx.size(); k < n; k++) {
                OwnerWorkerSideEffects fx = wave.sideEffects[borderFx.getInt(k)];
                if (fx != null) {
                    fx.flushOnServerThread();
                }
            }
        }
        if (borderPost != null) {
            for (int k = 0, n = borderPost.size(); k < n; k++) {
                int idx = borderPost.getInt(k);
                Entity e = wave.parallelArr[idx];
                if (!e.isRemoved()) {
                    if (ranWorkerPost != null && ranWorkerPost[idx]) {
                        if (hostPostNeeded) {
                            ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPost(e);
                        } else {
                            skippedHost++;
                        }
                    } else {
                        ServerThreadOwnerPhase.dispatchRegionBatchPost(e);
                    }
                }
            }
        }
        if (skippedHost > 0) {
            ServerThreadOwnerPhase.recordRegionBatchPostCount(skippedHost);
        }
        if (borderPortal != null) {
            for (int k = 0, n = borderPortal.size(); k < n; k++) {
                Entity e = wave.parallelArr[borderPortal.getInt(k)];
                if (e.portalProcess != null && !e.isRemoved()) {
                    ((EntityBridge) e).bridge$postTick();
                }
            }
        }
    }

    private static void flushWaveOnServerThread(PreparedWave wave, Consumer<Entity> vanillaTickAction) {
        int pOut = wave.parallelCount;
        int totalParallel = pOut + wave.inactiveParallelCount;
        if (totalParallel > 0) {
            if (wave.soloPre || wave.hostPreSkipped) {
                ServerThreadOwnerPhase.recordRegionBatchPreCount(totalParallel);
            }
            BATCH_WAVES.incrementAndGet();
            BATCH_ENTITIES_PARALLEL.addAndGet(totalParallel);
        }
        if (pOut > 0) {
            AtomicLongArray fxBits = wave.fxBits;
            flushRegionLocalEffectsPartitioned(wave, fxBits);
            if (wave.anyFailure.get()) {
                for (int i = 0; i < pOut; i++) {
                    if (wave.failures[i] != null) {
                        Entity e = wave.parallelArr[i];
                        CrashReport report = CrashReport.forThrowable(wave.failures[i], "Ticking entity");
                        try {
                            CrashReportCategory category = report.addCategory("Entity being ticked");
                            e.fillCrashReportCategory(category);
                        } catch (Throwable secondary) {
                            Throwable primary = report.getException();
                            if (primary != null && primary != secondary) {
                                primary.addSuppressed(secondary);
                            }
                        }
                        throw new ReportedException(report);
                    }
                }
            }
            if (wave.preBeDag != null && wave.preBeDag.macroRegionGateCount() >= 2
                && wave.parallelRegionOf != null) {
                flushParallelSettlementByMacroRegion(wave, fxBits);
            } else {
                for (int w = 0, wn = fxBits.length(); w < wn; w++) {
                    long bits = fxBits.get(w);
                    while (bits != 0L) {
                        int bit = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        int idx = (w << 6) | bit;
                        OwnerWorkerSideEffects fx = wave.sideEffects[idx];
                        if (fx != null && fx.hasHostOnlyEffects()) {
                            fx.flushOnServerThread();
                        }
                    }
                }
                if (wave.soloPost) {
                    if (wave.activeParallelCount > 0) {
                        ServerThreadOwnerPhase.recordRegionBatchPostCount(wave.activeParallelCount);
                    }
                } else {
                    boolean hostPostNeeded = ServerThreadOwnerPhase.hasHostPostListeners();
                    boolean[] inactiveFlags = wave.inactiveTickFlags;
                    boolean[] ranWorkerPost = wave.workerPostRan;
                    boolean[] preCanceled = wave.workerPreCanceled;
                    int skippedHost = 0;
                    for (int i = 0; i < pOut; i++) {
                        if (wave.failures[i] == null && (inactiveFlags == null || !inactiveFlags[i])
                                && (preCanceled == null || !preCanceled[i])) {
                            Entity e = wave.parallelArr[i];
                            if (!e.isRemoved()) {
                                if (ranWorkerPost != null && ranWorkerPost[i]) {
                                    if (hostPostNeeded) {
                                        ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPost(e);
                                    } else {
                                        skippedHost++;
                                    }
                                } else {
                                    ServerThreadOwnerPhase.dispatchRegionBatchPost(e);
                                }
                            }
                        }
                    }
                    if (skippedHost > 0) {
                        ServerThreadOwnerPhase.recordRegionBatchPostCount(skippedHost);
                    }
                }
                if (wave.anyPortal.get()) {
                    for (int i = 0; i < pOut; i++) {
                        Entity e = wave.parallelArr[i];
                        if (e.portalProcess != null && !e.isRemoved()) {
                            ((EntityBridge) e).bridge$postTick();
                        }
                    }
                }
            }
        }
        if (wave.unifiedModLaunch != null) {
            flushUnifiedModSideEffectsOnHost(wave, wave.unifiedModLaunch);
        }
        if (wave.preBeDag != null) {
            wave.preBeDag.releaseTierBAfterParallelEntities();
        }
        int sOut = wave.serialCount;
        if (wave.unifiedModLaunch != null) {
            List<Entity> hostSerial = wave.unifiedModLaunch.remainingHostSerial;
            if (hostSerial != null && !hostSerial.isEmpty()) {
                runHostSerialWithParallelPlayers(wave, hostSerial, vanillaTickAction);
            }
        } else if (wave.preparedPlayerWave != null) {
            BATCH_ENTITIES_SERIAL.addAndGet(wave.preparedPlayerWave.players().size());
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .finishPreparedPlayerEntityTicks(wave.preparedPlayerWave, vanillaTickAction::accept);
            runModAndHostSerialEntities(wave, wave.serialArr, sOut, vanillaTickAction);
        } else if (sOut > 0) {
            List<net.minecraft.server.level.ServerPlayer> parallelPlayers = null;
            List<Entity> serialOthers = null;
            boolean canDispatchPlayerEvents = (wave.soloPre && wave.soloPost)
                || ServerThreadOwnerPhase.hasPreAndPostDispatchers();
            if (sOut >= 2 && canDispatchPlayerEvents) {
                boolean foodListeners = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasFoodOrRegainListeners();
                for (int i = 0; i < sOut; i++) {
                    Entity e = wave.serialArr[i];
                    if (e == null || e.isRemoved()) {
                        continue;
                    }
                    if (e instanceof net.minecraft.server.level.ServerPlayer sp
                        && isParallelPlayerEntityTickEligible(sp, foodListeners)) {
                        if (parallelPlayers == null) {
                            parallelPlayers = new ArrayList<>(16);
                        }
                        parallelPlayers.add(sp);
                    } else {
                        if (serialOthers == null) {
                            serialOthers = new ArrayList<>(Math.max(16, sOut));
                        }
                        serialOthers.add(e);
                    }
                }
            }
            if (parallelPlayers != null && parallelPlayers.size() >= 2
                && io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasDisjointPlayerClusters(parallelPlayers)) {
                runParallelPlayersWithEvents(wave, parallelPlayers, null, vanillaTickAction);
                if (serialOthers != null && !serialOthers.isEmpty()) {
                    Entity[] rem = serialOthers.toArray(new Entity[0]);
                    runModAndHostSerialEntities(wave, rem, rem.length, vanillaTickAction);
                }
            } else {
                runModAndHostSerialEntities(wave, wave.serialArr, sOut, vanillaTickAction);
            }
        }
        RegionTickDagRuntime.releaseHostEntitiesGate(wave.level.dimension().location().toString());
    }

    private static void runModAndHostSerialEntities(PreparedWave wave, Entity[] candidates, int count,
                                                    Consumer<Entity> vanillaTickAction) {
        if (count <= 0) {
            return;
        }
        if (!KernelSettings.modParallelFast() || count < 2
                || ((!wave.soloPre || !wave.soloPost) && !ServerThreadOwnerPhase.hasPreAndPostDispatchers())) {
            BATCH_ENTITIES_SERIAL.addAndGet(count);
            for (int i = 0; i < count; i++) {
                Entity e = candidates[i];
                if (e != null && !e.isRemoved()) {
                    vanillaTickAction.accept(e);
                }
            }
            return;
        }

        ServerLevel level = wave.level;
        String worldId = level.dimension().location().toString();
        ModTopologyRuleRegistry.Resolution[] preResolved =
            candidates == wave.serialArr ? wave.preResolvedSerial : null;
        List<Entity> boundedCandidates = null;
        List<ModTopologyRuleRegistry.Resolution> boundedResolutions = null;
        List<Entity> laneCandidates = null;
        List<ModTopologyRuleRegistry.Resolution> laneResolutions = null;
        List<Entity> hostSerial = null;

        for (int i = 0; i < count; i++) {
            Entity e = candidates[i];
            if (e == null || e.isRemoved()) {
                continue;
            }
            ModTopologyRuleRegistry.Resolution res = preResolved != null && i < preResolved.length
                ? preResolved[i]
                : tryResolveModParallelEntity(wave.shouldDiscard, worldId, e);
            if (res == null) {
                if (hostSerial == null) {
                    hostSerial = new ArrayList<>(Math.max(8, count - i));
                }
                hostSerial.add(e);
                continue;
            }
            e.checkDespawn();
            if (e.isRemoved()) {
                continue;
            }
            if (wave.activationCheck && !ActivationRange.checkIfActive(e)) {
                if (hostSerial == null) {
                    hostSerial = new ArrayList<>(Math.max(8, count - i));
                }
                hostSerial.add(e);
                continue;
            }
            if (res.tier() == ModDomain.Tier.L1_LANE) {
                if (laneCandidates == null) {
                    laneCandidates = new ArrayList<>(Math.min(count, 32));
                    laneResolutions = new ArrayList<>(Math.min(count, 32));
                }
                laneCandidates.add(e);
                laneResolutions.add(res);
            } else {
                if (boundedCandidates == null) {
                    boundedCandidates = new ArrayList<>(Math.min(count, 64));
                    boundedResolutions = new ArrayList<>(Math.min(count, 64));
                }
                boundedCandidates.add(e);
                boundedResolutions.add(res);
            }
        }

        if ((boundedCandidates != null && !boundedCandidates.isEmpty())
                || (laneCandidates != null && !laneCandidates.isEmpty())) {
            WorkerPool entityPool = SharedRuntime.shared().pool();
            int workerCount = entityPool != null ? Math.max(1, entityPool.count()) : 1;
            long budgetTickSeq = wave.serverTick;
            ModEntityRunState runState = new ModEntityRunState();
            ModTopologyWaveRuntime.PreparedWave preparedModWave = null;
            boolean[] boundedAdmitted = null;
            int[] boundedSlot = null;

            if (boundedCandidates != null && !boundedCandidates.isEmpty()) {
                int bCount = boundedCandidates.size();
                boundedSlot = new int[bCount];
                Arrays.fill(boundedSlot, -1);
                List<ModTopologyWaveRuntime.WorkUnit> boundedUnits = new ArrayList<>(bCount);
                for (int bi = 0; bi < bCount; bi++) {
                    Entity entity = boundedCandidates.get(bi);
                    ModTopologyRuleRegistry.Resolution res = boundedResolutions.get(bi);
                    BlockPos pos = entity.blockPosition();
                    int radius = res.footprintRadius();
                    long[] seed = buildModEntitySeedChunks(entity, pos, radius,
                        CREATE_SUPER_GLUE_CIRCUIT_KEY.equals(res.circuitKey()));
                    boundedUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seed, radius,
                        new BoundedEntityAction(bi, entity, level, boundedSlot, runState,
                            false, wave.soloPost)));
                }
                ModTopologyWaveRuntime.PreparedWave rawBounded =
                    ModTopologyWaveRuntime.prepareWave(worldId, boundedUnits);
                if (rawBounded != null && rawBounded.islandCount() > 0) {
                    boolean[] entityMask = rawBounded.selectActiveIslands(
                        worldId, budgetTickSeq, workerCount, RegionBudgetScheduler.DOMAIN_ENTITY);
                    if (entityMask != null) {
                        boundedAdmitted = markAdmittedBoundedCandidates(rawBounded, entityMask, bCount);
                        preparedModWave = rawBounded.filterByMask(entityMask);
                    } else {
                        preparedModWave = rawBounded;
                    }
                }
            }

            List<Entity> modEntities = new ArrayList<>(
                (boundedCandidates != null ? boundedCandidates.size() : 0)
                    + (laneCandidates != null ? laneCandidates.size() : 0));
            int admittedBoundedCount = 0;
            if (boundedCandidates != null) {
                for (int bi = 0, bCount = boundedCandidates.size(); bi < bCount; bi++) {
                    if (boundedAdmitted != null && !boundedAdmitted[bi]) {
                        continue;
                    }
                    Entity e = boundedCandidates.get(bi);
                    e.setOldPosAndRot();
                    e.tickCount++;
                    if (!wave.soloPre) {
                        if (!ServerThreadOwnerPhase.dispatchRegionBatchPreAllowed(e) || e.isRemoved()) {
                            continue;
                        }
                    }
                    int slot = modEntities.size();
                    modEntities.add(e);
                    boundedSlot[bi] = slot;
                    admittedBoundedCount++;
                }
            }
            if (admittedBoundedCount == 0) {
                preparedModWave = null;
            }

            ModTopologyWaveRuntime.PreparedWave preparedLaneWave = null;
            boolean[] laneAdmitted = null;
            int[] laneSlot = null;
            if (laneCandidates != null && !laneCandidates.isEmpty()) {
                int lCount = laneCandidates.size();
                laneSlot = new int[lCount];
                Arrays.fill(laneSlot, -1);
                List<ModTopologyWaveRuntime.WorkUnit> laneUnits = new ArrayList<>(lCount);
                for (int li = 0; li < lCount; li++) {
                    Entity entity = laneCandidates.get(li);
                    ModTopologyRuleRegistry.Resolution res = laneResolutions.get(li);
                    BlockPos pos = entity.blockPosition();
                    int radius = res.footprintRadius();
                    long[] seed = buildModEntitySeedChunks(entity, pos, radius, false);
                    laneUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seed, radius,
                        new BoundedEntityAction(li, entity, level, laneSlot, runState,
                            false, wave.soloPost)));
                }
                ModTopologyWaveRuntime.PreparedWave rawLane =
                    ModTopologyWaveRuntime.prepareWave(worldId, laneUnits);
                if (rawLane != null && rawLane.islandCount() > 0) {
                    boolean[] laneMask = rawLane.selectActiveLaneIslands(
                        worldId, budgetTickSeq, RegionBudgetScheduler.DOMAIN_ENTITY);
                    if (laneMask != null) {
                        laneAdmitted = markAdmittedBoundedCandidates(rawLane, laneMask, lCount);
                        preparedLaneWave = rawLane.filterByMask(laneMask);
                    } else {
                        preparedLaneWave = rawLane;
                    }
                }
                int admittedLaneCount = 0;
                for (int li = 0; li < lCount; li++) {
                    if (laneAdmitted != null && !laneAdmitted[li]) {
                        continue;
                    }
                    Entity entity = laneCandidates.get(li);
                    entity.setOldPosAndRot();
                    entity.tickCount++;
                    if (!wave.soloPre) {
                        if (!ServerThreadOwnerPhase.dispatchRegionBatchPreAllowed(entity) || entity.isRemoved()) {
                            continue;
                        }
                    }
                    int slot = modEntities.size();
                    modEntities.add(entity);
                    laneSlot[li] = slot;
                    admittedLaneCount++;
                }
                if (admittedLaneCount == 0) {
                    preparedLaneWave = null;
                }
            }

            int mCount = modEntities.size();
            if (mCount > 0 && (preparedModWave != null || preparedLaneWave != null)) {
                runState.sideEffects = new OwnerWorkerSideEffects[mCount];
                runState.workerPostRan = new boolean[mCount];
                runState.unitExecuted = new boolean[mCount];
                if (wave.soloPre) {
                    ServerThreadOwnerPhase.recordRegionBatchPreCount(mCount);
                }
                Runnable hostOverlapWork = null;
                List<Entity> postWaveHostSerial = hostSerial;
                if (preparedModWave != null && hostSerial != null && !hostSerial.isEmpty()) {
                    List<Entity> disjoint = null;
                    List<Entity> remainingHost = null;
                    for (int i = 0, hn = hostSerial.size(); i < hn; i++) {
                        Entity he = hostSerial.get(i);
                        if (he == null || he.isRemoved()) {
                            continue;
                        }
                        long ck = ChunkPos.asLong(he.getBlockX() >> 4, he.getBlockZ() >> 4);
                        boolean overlapsMod = preparedModWave.ownsChunkWithinRadius(ck, 2)
                            || (preparedLaneWave != null && preparedLaneWave.ownsChunkWithinRadius(ck, 2));
                        if (!overlapsMod) {
                            if (disjoint == null) {
                                disjoint = new ArrayList<>(8);
                            }
                            disjoint.add(he);
                        } else {
                            if (remainingHost == null) {
                                remainingHost = new ArrayList<>(8);
                            }
                            remainingHost.add(he);
                        }
                    }
                    if (disjoint != null && !disjoint.isEmpty()) {
                        final List<Entity> overlapList = disjoint;
                        BATCH_ENTITIES_SERIAL.addAndGet(overlapList.size());
                        hostOverlapWork = () -> {
                            for (int i = 0, on = overlapList.size(); i < on; i++) {
                                Entity he = overlapList.get(i);
                                if (!he.isRemoved()) {
                                    vanillaTickAction.accept(he);
                                }
                                if ((i & 3) == 3) {
                                    ModTopologyWaveRuntime.pumpCooperativeHostOnce();
                                }
                            }
                        };
                        postWaveHostSerial = remainingHost;
                    }
                }
                if (preparedModWave != null && preparedLaneWave != null) {
                    ModTopologyWaveRuntime.ActiveWave unifiedActive =
                        entityPool != null && entityPool.accepting() && entityPool.count() > 1
                            ? ModTopologyWaveRuntime.launchUnifiedWavesAsync(
                                entityPool, level, ModDomain.Kind.ENTITY, preparedModWave,
                                preparedLaneWave, true, null, budgetTickSeq)
                            : null;
                    if (unifiedActive != null) {
                        try {
                            if (hostOverlapWork != null) {
                                hostOverlapWork.run();
                            }
                        } finally {
                            unifiedActive.awaitAndFinishOnHost();
                        }
                    } else {
                        ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                            preparedModWave, hostOverlapWork, null, budgetTickSeq);
                        ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                            preparedLaneWave, null, null, budgetTickSeq);
                    }
                } else if (preparedModWave != null) {
                    ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                        preparedModWave, hostOverlapWork, null, budgetTickSeq);
                } else if (preparedLaneWave != null) {
                    ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY,
                        preparedLaneWave, hostOverlapWork, null, budgetTickSeq);
                } else if (hostOverlapWork != null) {
                    hostOverlapWork.run();
                }
                hostSerial = postWaveHostSerial;

                int executedCount = 0;
                for (int i = 0; i < mCount; i++) {
                    if (runState.unitExecuted[i]) {
                        executedCount++;
                    }
                }
                if (executedCount > 0) {
                    BATCH_ENTITIES_PARALLEL.addAndGet(executedCount);
                }
                if (runState.anyFx.get()) {
                    for (int i = 0; i < mCount; i++) {
                        OwnerWorkerSideEffects fx = runState.sideEffects[i];
                        if (fx != null) {
                            fx.flushOnServerThread();
                        }
                    }
                }
                if (wave.soloPost) {
                    if (executedCount > 0) {
                        ServerThreadOwnerPhase.recordRegionBatchPostCount(executedCount);
                    }
                } else {
                    boolean hostPostNeeded = ServerThreadOwnerPhase.hasHostPostListeners();
                    int skippedHost = 0;
                    for (int i = 0; i < mCount; i++) {
                        if (!runState.unitExecuted[i]) {
                            continue;
                        }
                        Entity entity = modEntities.get(i);
                        if (!entity.isRemoved()) {
                            if (runState.workerPostRan[i]) {
                                if (hostPostNeeded) {
                                    ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPost(entity);
                                } else {
                                    skippedHost++;
                                }
                            } else {
                                ServerThreadOwnerPhase.dispatchRegionBatchPost(entity);
                            }
                        }
                    }
                    if (skippedHost > 0) {
                        ServerThreadOwnerPhase.recordRegionBatchPostCount(skippedHost);
                    }
                }
                if (runState.anyPortal.get()) {
                    for (int i = 0; i < mCount; i++) {
                        if (!runState.unitExecuted[i]) {
                            continue;
                        }
                        Entity entity = modEntities.get(i);
                        if (entity.portalProcess != null && !entity.isRemoved()) {
                            ((EntityBridge) entity).bridge$postTick();
                        }
                    }
                }
            }
        }

        if (hostSerial != null && !hostSerial.isEmpty()) {
            BATCH_ENTITIES_SERIAL.addAndGet(hostSerial.size());
            for (int i = 0, hn = hostSerial.size(); i < hn; i++) {
                Entity e = hostSerial.get(i);
                if (!e.isRemoved()) {
                    vanillaTickAction.accept(e);
                }
            }
        }
    }

    private record SpatialResKey(Class<?> type, long chunkKey, String worldId) {
    }

    private static final class SpatialResolutionCache {
        private static final int MAX_SIZE = 4096;

        private record Snapshot(int ruleVer, long circuitVer, long adaptiveVer,
                                ConcurrentHashMap<SpatialResKey, ModTopologyRuleRegistry.Resolution> entries) {
            boolean matches(int rv, long cv, long av) {
                return ruleVer == rv && circuitVer == cv && adaptiveVer == av;
            }
        }

        private final AtomicReference<Snapshot> snapshot = new AtomicReference<>(
            new Snapshot(-1, -1L, -1L, new ConcurrentHashMap<>(256)));

        ModTopologyRuleRegistry.Resolution getOrResolve(Entity entity, Class<?> type, String worldId,
                                                        BlockPos pos) {
            int rv = ModTopologyRuleRegistry.version();
            long cv = io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker.version();
            long av = io.izzel.arclight.common.prts.kernel.domain.modcompat.AdaptiveFootprintRegistry.version();
            Snapshot snap = snapshot.get();
            if (!snap.matches(rv, cv, av)) {
                Snapshot next = new Snapshot(rv, cv, av, new ConcurrentHashMap<>(256));
                snapshot.compareAndSet(snap, next);
                snap = snapshot.get();
            }
            if (!ModTopologyRuleRegistry.hasZeroAccessorChain(type)) {
                return ModTopologyRuleRegistry.resolve(entity, worldId, pos, Long.MIN_VALUE, ModDomain.Kind.ENTITY);
            }
            long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
            SpatialResKey key = new SpatialResKey(type, ck, worldId);
            if (snap.matches(rv, cv, av)) {
                ModTopologyRuleRegistry.Resolution cached = snap.entries.get(key);
                if (cached != null) {
                    return cached;
                }
            }
            ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                entity, worldId, pos, Long.MIN_VALUE, ModDomain.Kind.ENTITY);
            if (res != null && res.processMutexKey().isEmpty()
                    && (res.topologyKey().isEmpty() || res.topologyKey().startsWith("spatial:"))
                    && snap.matches(rv, cv, av) && snapshot.get() == snap) {
                if (snap.entries.size() >= MAX_SIZE) {
                    Snapshot rotated = new Snapshot(rv, cv, av, new ConcurrentHashMap<>(256));
                    snapshot.compareAndSet(snap, rotated);
                    Snapshot cur = snapshot.get();
                    if (cur.matches(rv, cv, av)) {
                        cur.entries.putIfAbsent(key, res);
                    }
                } else {
                    snap.entries.putIfAbsent(key, res);
                }
            }
            return res;
        }
    }

    private static final SpatialResolutionCache SPATIAL_ENTITY_RES_CACHE = new SpatialResolutionCache();

    private static final class EntityWaveScratch {
        ModTopologyRuleRegistry.Resolution[] resolved = new ModTopologyRuleRegistry.Resolution[64];
        final List<Entity> boundedCandidates = new ArrayList<>(64);
        final List<ModTopologyRuleRegistry.Resolution> boundedResolutions = new ArrayList<>(64);
        final List<Entity> laneCandidates = new ArrayList<>(32);
        final List<ModTopologyRuleRegistry.Resolution> laneResolutions = new ArrayList<>(32);

        ModTopologyRuleRegistry.Resolution[] ensureResolved(int size) {
            if (resolved.length < size) {
                resolved = new ModTopologyRuleRegistry.Resolution[Integer.highestOneBit(size) << 1];
            }
            return resolved;
        }

        void reset(int usedResolved) {
            Arrays.fill(resolved, 0, Math.min(usedResolved, resolved.length), null);
            boundedCandidates.clear();
            boundedResolutions.clear();
            laneCandidates.clear();
            laneResolutions.clear();
        }
    }

    private static final ThreadLocal<EntityWaveScratch> ENTITY_WAVE_SCRATCH =
        ThreadLocal.withInitial(EntityWaveScratch::new);

    private static ModTopologyRuleRegistry.Resolution tryResolveModParallelEntity(
            Predicate<Entity> shouldDiscard, String worldId, Entity entity) {
        if (entity instanceof Player || !entity.isAlive() || entity.isPassenger()
                || entity.portalProcess != null || shouldDiscard.test(entity)) {
            return null;
        }
        Class<?> type = entity.getClass();
        EntityClassFastMeta meta = ENTITY_CLASS_META.get(type);
        if (meta.vanillaPackage()) {
            return tryResolveVanillaForeignAiEntity(worldId, entity, type, meta);
        }
        if (EntityAdmissionPolicy.isQuarantined(type) || meta.compatBoss()) {
            return null;
        }
        if (entity.isVehicle() && hasHostOnlyPassenger(worldId, entity)) {
            return null;
        }
        ModTopologyRuleRegistry.Resolution res =
            SPATIAL_ENTITY_RES_CACHE.getOrResolve(entity, type, worldId, entity.blockPosition());
        return res.tier().allowsParallelWave() ? res : null;
    }

    /** Routes admitted vanilla entity classes carrying third-party AI goals or safe non-player
     * vehicle-passenger groups through the spatial topology wave with per-class circuit-breaker
     * demotion instead of dropping them to host serial. */
    private static ModTopologyRuleRegistry.Resolution tryResolveVanillaForeignAiEntity(
            String worldId, Entity entity, Class<?> type, EntityClassFastMeta meta) {
        if (EntityAdmissionPolicy.isQuarantined(type) || meta.compatTier()) {
            return null;
        }
        if (entity.isVehicle()) {
            if (!isSafeAtomicVehicleGroup(entity)) {
                return null;
            }
        }
        if (entity instanceof LivingEntity living && (living.hurtTime != 0 || living.isSleeping())) {
            return null;
        }
        if (entity instanceof Mob mob) {
            if (mob.isNoAi()) {
                return null;
            }
            if (mob instanceof Villager v && (v.isSleeping() || v.getPose() == Pose.SLEEPING)) {
                return null;
            }
        }
        String classKey = meta.classKey();
        ModDomain.Tier effective = io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker
            .effectiveTier(classKey, ModDomain.Kind.ENTITY, ModDomain.Tier.L1_5_TOPOLOGY);
        if (!effective.allowsParallelWave()) {
            return null;
        }
        if (effective == ModDomain.Tier.L1_LANE) {
            String laneKey = meta.laneKey();
            return new ModTopologyRuleRegistry.Resolution(ModDomain.Tier.L1_LANE, "minecraft",
                "vanilla-mod-ai", classKey, laneKey, laneKey, 0, false);
        }
        return new ModTopologyRuleRegistry.Resolution(effective, "minecraft",
            "vanilla-mod-ai", classKey, "", "", 0, false);
    }

    private static boolean isSafeAtomicVehicleGroup(Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p instanceof Player || !p.isAlive() || p.portalProcess != null) {
                return false;
            }
            Class<?> pType = p.getClass();
            if (EntityAdmissionPolicy.isQuarantined(pType)) {
                return false;
            }
            EntityClassFastMeta pMeta = ENTITY_CLASS_META.get(pType);
            if (!pMeta.vanillaPackage() || pMeta.compatTier()) {
                return false;
            }
            if (p.isVehicle() && !isSafeAtomicVehicleGroup(p)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasHostOnlyPassenger(String worldId, Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p instanceof Player || !p.isAlive() || p.portalProcess != null) {
                return true;
            }
            Class<?> pType = p.getClass();
            EntityClassFastMeta pMeta = ENTITY_CLASS_META.get(pType);
            if (EntityAdmissionPolicy.isQuarantined(pType) || pMeta.compatBoss()) {
                return true;
            }
            if (!pMeta.vanillaPackage()) {
                ModTopologyRuleRegistry.Resolution pRes = ModTopologyRuleRegistry.resolve(
                    p, worldId, p.blockPosition(), Long.MIN_VALUE, ModDomain.Kind.ENTITY);
                if (!pRes.tier().allowsParallelWave()) {
                    return true;
                }
            }
            if (p.isVehicle() && hasHostOnlyPassenger(worldId, p)) {
                return true;
            }
        }
        return false;
    }

    private static void tickModEntityBody(ServerLevel level, Entity entity) {
        entity.tick();
        if (!entity.isRemoved() && entity.isVehicle()) {
            tickModPassengers(level, entity);
        }
    }

    private static void tickModPassengers(ServerLevel level, Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p.isRemoved() || !p.isAlive() || p.getVehicle() != vehicle) {
                continue;
            }
            if (level != null && level.getEntities() != null && level.getEntity(p.getId()) != p) {
                continue;
            }
            p.setOldPosAndRot();
            p.tickCount++;
            p.rideTick();
            if (!p.isRemoved() && p.isVehicle()) {
                tickModPassengers(level, p);
            }
        }
    }

    private static boolean isParallelPlayerEntityTickEligible(net.minecraft.server.level.ServerPlayer sp,
                                                              boolean foodListeners) {
        if (sp.getClass() != net.minecraft.server.level.ServerPlayer.class
            || !sp.isAlive() || sp.isRemoved() || sp.wonGame
            || sp.isPassenger() || sp.isVehicle()
            || sp.isSleeping() || sp.isChangingDimension()
            || sp.portalProcess != null
            || sp.containerMenu != sp.inventoryMenu
            || !((Object) sp.gameMode instanceof io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.GameModeBridge gm
                && !gm.prts$hasDelayedDestroy())) {
            return false;
        }
        if (!sp.getAbilities().invulnerable) {
            if (sp.hurtTime > 0 || sp.isOnFire() || sp.isInLava()
                || sp.getAirSupply() < sp.getMaxAirSupply()) {
                return false;
            }
            var food = sp.getFoodData();
            if (sp.getHealth() <= 0.0F || food.getFoodLevel() <= 0) {
                return false;
            }
            if (foodListeners
                && (sp.getHealth() < sp.getMaxHealth() || food.getExhaustionLevel() >= 3.5F)) {
                return false;
            }
        }
        ServerLevel lvl = sp.serverLevel();
        return io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.isParallelEligible(lvl);
    }

    private static boolean isBaseParallelEligible(Entity e) {
        if (e instanceof Player || !e.isAlive() || e.isPassenger() || e.isVehicle()
            || e.portalProcess != null) {
            return false;
        }
        if (e instanceof LivingEntity living && (living.hurtTime != 0 || living.isSleeping())) {
            return false;
        }
        if (e instanceof Mob mob) {
            if (mob.isNoAi()) {
                return false;
            }
            if (mob instanceof Villager v) {
                if (v.getPose() == Pose.SLEEPING
                    || v.getBrain().isActive(Activity.REST)
                    || v.getBrain().isActive(Activity.PANIC)
                    || (!KernelSettings.modParallelFast()
                        && !ServerAiStepPrefixProgram.selectorsClear(v.goalSelector, v.targetSelector))) {
                    return false;
                }
            }
        }
        return EntityAdmissionPolicy.admits(e);
    }

    /** True for admitted vanilla LivingEntities whose inactiveTick only increments local counters
     * (tickCount + noActionTime) with zero world reads or mutations. */
    private static boolean isFastParallelInactive(Entity e) {
        if (!(e instanceof LivingEntity) || e instanceof Villager) {
            return false;
        }
        if (!e.getClass().getName().startsWith("net.minecraft.")) {
            return false;
        }
        if (e instanceof net.minecraft.world.entity.AgeableMob am) {
            return am.getAge() == 0
                && !((io.izzel.arclight.common.bridge.core.world.entity.AgeableMobBridge) am)
                    .bridge$isAgeLocked();
        }
        return true;
    }

    private static UnifiedModLaunch prepareUnifiedModLaunch(ServerLevel level, WorkerPool pool,
                                                            boolean activationCheck,
                                                            Predicate<Entity> shouldDiscard,
                                                            Entity[] serialArr, int sOut,
                                                            boolean soloPre, boolean hostPreNeeded,
                                                            boolean workerPreNeeded, boolean soloPost) {
        String worldId = level.dimension().location().toString();
        EntityWaveScratch waveScratch = ENTITY_WAVE_SCRATCH.get();
        ModTopologyRuleRegistry.Resolution[] resolved = waveScratch.ensureResolved(sOut);
        try {
            if (sOut >= 64 && pool != null && pool.accepting() && pool.count() >= 2) {
                pool.parallelForIndexed(sOut, 32, Math.min(6, pool.count()), (slot, from, to) -> {
                    for (int i = from; i < to; i++) {
                        Entity e = serialArr[i];
                        if (e != null && !e.isRemoved()) {
                            resolved[i] = tryResolveModParallelEntity(shouldDiscard, worldId, e);
                        }
                    }
                });
            } else {
                for (int i = 0; i < sOut; i++) {
                    Entity e = serialArr[i];
                    if (e != null && !e.isRemoved()) {
                        resolved[i] = tryResolveModParallelEntity(shouldDiscard, worldId, e);
                    }
                }
            }
            List<Entity> boundedCandidates = waveScratch.boundedCandidates;
            List<ModTopologyRuleRegistry.Resolution> boundedResolutions = waveScratch.boundedResolutions;
            List<Entity> laneCandidates = waveScratch.laneCandidates;
            List<ModTopologyRuleRegistry.Resolution> laneResolutions = waveScratch.laneResolutions;
            List<Entity> hostSerial = null;
            for (int i = 0; i < sOut; i++) {
                Entity e = serialArr[i];
                if (e == null || e.isRemoved()) {
                    continue;
                }
                ModTopologyRuleRegistry.Resolution res = resolved[i];
                if (res == null) {
                    if (hostSerial == null) {
                        hostSerial = new ArrayList<>(Math.max(8, sOut - i));
                    }
                    hostSerial.add(e);
                    continue;
                }
                e.checkDespawn();
                if (e.isRemoved()) {
                    continue;
                }
                if (activationCheck && !ActivationRange.checkIfActive(e)) {
                    if (hostSerial == null) {
                        hostSerial = new ArrayList<>(Math.max(8, sOut - i));
                    }
                    hostSerial.add(e);
                    continue;
                }
                if (res.tier() == ModDomain.Tier.L1_LANE) {
                    laneCandidates.add(e);
                    laneResolutions.add(res);
                } else {
                    boundedCandidates.add(e);
                    boundedResolutions.add(res);
                }
            }
            if (boundedCandidates.isEmpty() && laneCandidates.isEmpty()) {
                return null;
            }

            long budgetTickSeq = level.getServer() != null ? level.getServer().getTickCount() : level.getGameTime();
            int workerCount = pool != null ? Math.max(1, pool.count()) : 1;
            ModEntityRunState runState = new ModEntityRunState();
            ModTopologyWaveRuntime.PreparedWave preparedModWave = null;
            boolean[] boundedAdmitted = null;
            int[] boundedSlot = null;
            List<ModTopologyWaveRuntime.WorkUnit> boundedUnits = null;
            if (!boundedCandidates.isEmpty()) {
                int bCount = boundedCandidates.size();
                boundedSlot = new int[bCount];
                Arrays.fill(boundedSlot, -1);
                boundedUnits = new ArrayList<>(bCount);
                for (int bi = 0; bi < bCount; bi++) {
                    Entity entity = boundedCandidates.get(bi);
                    ModTopologyRuleRegistry.Resolution res = boundedResolutions.get(bi);
                    BlockPos pos = entity.blockPosition();
                    int radius = res.footprintRadius();
                    long[] seed = buildModEntitySeedChunks(entity, pos, radius,
                        CREATE_SUPER_GLUE_CIRCUIT_KEY.equals(res.circuitKey()));
                    boundedUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seed, radius,
                        new BoundedEntityAction(bi, entity, level, boundedSlot, runState,
                            workerPreNeeded, soloPost)));
                }
            }

            ModTopologyWaveRuntime.PreparedWave preparedLaneWave = null;
            boolean[] laneAdmitted = null;
            int[] laneSlot = null;
            List<ModTopologyWaveRuntime.WorkUnit> laneUnits = null;
            if (!laneCandidates.isEmpty()) {
                int lCount = laneCandidates.size();
                laneSlot = new int[lCount];
                Arrays.fill(laneSlot, -1);
                laneUnits = new ArrayList<>(lCount);
                for (int li = 0; li < lCount; li++) {
                    Entity entity = laneCandidates.get(li);
                    ModTopologyRuleRegistry.Resolution res = laneResolutions.get(li);
                    BlockPos pos = entity.blockPosition();
                    int radius = res.footprintRadius();
                    long[] seed = buildModEntitySeedChunks(entity, pos, radius, false);
                    laneUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seed, radius,
                        new BoundedEntityAction(li, entity, level, laneSlot, runState,
                            workerPreNeeded, soloPost)));
                }
            }

            boolean offloadPrep = pool != null && pool.accepting() && pool.count() >= 2
                && ((boundedUnits != null && boundedUnits.size() >= 8)
                    || (laneUnits != null && laneUnits.size() >= 8)
                    || (boundedUnits != null && laneUnits != null));
            PreparedEntityWaveResult boundedRes = null;
            PreparedEntityWaveResult laneRes = null;
            if (offloadPrep) {
                java.util.concurrent.CompletableFuture<PreparedEntityWaveResult> boundedFuture = null;
                java.util.concurrent.CompletableFuture<PreparedEntityWaveResult> laneFuture = null;
                if (boundedUnits != null) {
                    final List<ModTopologyWaveRuntime.WorkUnit> bUnitsRef = boundedUnits;
                    final int bCount = boundedCandidates.size();
                    boundedFuture = new java.util.concurrent.CompletableFuture<>();
                    final java.util.concurrent.CompletableFuture<PreparedEntityWaveResult> bf = boundedFuture;
                    Runnable task = () -> {
                        try {
                            bf.complete(prepareEntityWaveOnWorker(
                                worldId, bUnitsRef, bCount, budgetTickSeq, workerCount, false));
                        } catch (Throwable t) {
                            bf.completeExceptionally(t);
                        }
                    };
                    if (!pool.submitFast(task)) {
                        task.run();
                    }
                }
                if (laneUnits != null) {
                    final List<ModTopologyWaveRuntime.WorkUnit> lUnitsRef = laneUnits;
                    final int lCount = laneCandidates.size();
                    laneFuture = new java.util.concurrent.CompletableFuture<>();
                    final java.util.concurrent.CompletableFuture<PreparedEntityWaveResult> lf = laneFuture;
                    Runnable task = () -> {
                        try {
                            lf.complete(prepareEntityWaveOnWorker(
                                worldId, lUnitsRef, lCount, budgetTickSeq, workerCount, true));
                        } catch (Throwable t) {
                            lf.completeExceptionally(t);
                        }
                    };
                    if (!pool.submitFast(task)) {
                        task.run();
                    }
                }
                if (boundedFuture != null) {
                    if (!boundedFuture.isDone()) {
                        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                            boundedFuture, true, true, null);
                    }
                    boundedRes = boundedFuture.join();
                }
                if (laneFuture != null) {
                    if (!laneFuture.isDone()) {
                        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                            laneFuture, true, true, null);
                    }
                    laneRes = laneFuture.join();
                }
            } else {
                if (boundedUnits != null) {
                    boundedRes = prepareEntityWaveOnWorker(
                        worldId, boundedUnits, boundedCandidates.size(), budgetTickSeq, workerCount, false);
                }
                if (laneUnits != null) {
                    laneRes = prepareEntityWaveOnWorker(
                        worldId, laneUnits, laneCandidates.size(), budgetTickSeq, workerCount, true);
                }
            }
            if (boundedRes != null) {
                preparedModWave = boundedRes.wave;
                boundedAdmitted = boundedRes.admitted;
            }
            if (laneRes != null) {
                preparedLaneWave = laneRes.wave;
                laneAdmitted = laneRes.admitted;
            }

            List<Entity> modEntities = new ArrayList<>(boundedCandidates.size() + laneCandidates.size());
            int admittedBoundedCount = 0;
            for (int bi = 0, bCount = boundedCandidates.size(); bi < bCount; bi++) {
                if (boundedAdmitted != null && !boundedAdmitted[bi]) {
                    continue;
                }
                Entity e = boundedCandidates.get(bi);
                e.setOldPosAndRot();
                e.tickCount++;
                if (hostPreNeeded) {
                    if (!ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPreAllowed(e) || e.isRemoved()) {
                        continue;
                    }
                }
                int slot = modEntities.size();
                modEntities.add(e);
                boundedSlot[bi] = slot;
                admittedBoundedCount++;
            }
            if (admittedBoundedCount == 0) {
                preparedModWave = null;
            }

            if (!laneCandidates.isEmpty()) {
                int lCount = laneCandidates.size();
                int admittedLaneCount = 0;
                for (int li = 0; li < lCount; li++) {
                    if (laneAdmitted != null && !laneAdmitted[li]) {
                        continue;
                    }
                    Entity entity = laneCandidates.get(li);
                    entity.setOldPosAndRot();
                    entity.tickCount++;
                    if (hostPreNeeded) {
                        if (!ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPreAllowed(entity) || entity.isRemoved()) {
                            continue;
                        }
                    }
                    int slot = modEntities.size();
                    modEntities.add(entity);
                    laneSlot[li] = slot;
                    admittedLaneCount++;
                }
                if (admittedLaneCount == 0) {
                    preparedLaneWave = null;
                }
            }

            int mCount = modEntities.size();
            if (mCount == 0 || (preparedModWave == null && preparedLaneWave == null)) {
                if (boundedAdmitted != null || laneAdmitted != null) {
                    return new UnifiedModLaunch(List.of(), null, null, null, null,
                        runState.anyFx, runState.anyPortal, runState, null, null, hostSerial, budgetTickSeq);
                }
                return null;
            }
            runState.sideEffects = new OwnerWorkerSideEffects[mCount];
            runState.workerPostRan = new boolean[mCount];
            runState.workerPreCanceled = workerPreNeeded ? new boolean[mCount] : null;
            runState.unitExecuted = new boolean[mCount];
            if (soloPre || !hostPreNeeded) {
                ServerThreadOwnerPhase.recordRegionBatchPreCount(mCount);
            }
            return new UnifiedModLaunch(modEntities, runState.sideEffects, runState.workerPostRan,
                runState.workerPreCanceled, runState.unitExecuted, runState.anyFx, runState.anyPortal,
                runState, preparedModWave, preparedLaneWave, hostSerial, budgetTickSeq);
        } finally {
            waveScratch.reset(sOut);
        }
    }

    private record PreparedEntityWaveResult(ModTopologyWaveRuntime.PreparedWave wave, boolean[] admitted) {
    }

    private static PreparedEntityWaveResult prepareEntityWaveOnWorker(
            String worldId, List<ModTopologyWaveRuntime.WorkUnit> units, int candidateCount,
            long budgetTickSeq, int workerCount, boolean lane) {
        ModTopologyWaveRuntime.PreparedWave raw = ModTopologyWaveRuntime.prepareWave(worldId, units);
        if (raw == null || raw.islandCount() <= 0) {
            return null;
        }
        boolean[] mask = lane
            ? raw.selectActiveLaneIslands(worldId, budgetTickSeq, RegionBudgetScheduler.DOMAIN_ENTITY)
            : raw.selectActiveIslands(worldId, budgetTickSeq, workerCount, RegionBudgetScheduler.DOMAIN_ENTITY);
        if (mask != null) {
            return new PreparedEntityWaveResult(
                raw.filterByMask(mask),
                markAdmittedBoundedCandidates(raw, mask, candidateCount));
        }
        return new PreparedEntityWaveResult(raw, null);
    }

    private static RegionTickDagRuntime.PreLaunchedBeDag awaitPreLaunchedBeDag(
            java.util.concurrent.CompletableFuture<RegionTickDagRuntime.PreLaunchedBeDag> future,
            RegionTickDagRuntime.PreLaunchedBeDag[] fallbackRef) {
        if (future == null) {
            return fallbackRef[0];
        }
        if (!future.isDone()) {
            io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                future, true, true, null);
        }
        RegionTickDagRuntime.PreLaunchedBeDag dag = future.join();
        fallbackRef[0] = dag;
        return dag;
    }

    private static boolean[] markAdmittedBoundedCandidates(ModTopologyWaveRuntime.PreparedWave rawBounded,
                                                           boolean[] entityMask, int candidateCount) {
        boolean[] admitted = new boolean[candidateCount];
        ModTopologyWaveRuntime.SuperIsland[] islands = rawBounded.islands();
        for (int i = 0; i < islands.length; i++) {
            if (!entityMask[i]) {
                continue;
            }
            List<ModTopologyWaveRuntime.WorkUnit> uList = islands[i].units();
            for (int u = 0, un = uList.size(); u < un; u++) {
                BoundedEntityAction act = (BoundedEntityAction) uList.get(u).action();
                admitted[act.candidateIdx] = true;
            }
        }
        return admitted;
    }

    private static void runModEntityUnitBody(ServerLevel level, Entity entity, int unitIdx,
                                             ModEntityRunState state,
                                             boolean workerPreNeeded, boolean soloPost) {
        if (entity.isRemoved()) {
            return;
        }
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread || ModWaveScope.active()) {
            final int preChunkX = entity.getBlockX() >> 4;
            final int preChunkZ = entity.getBlockZ() >> 4;
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            OwnerRandomContext.enter(level, entity, "mod-entity");
            OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(entity, null);
            try {
                if (workerPreNeeded
                        && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(entity) || entity.isRemoved())) {
                    state.workerPreCanceled[unitIdx] = true;
                    return;
                }
                state.unitExecuted[unitIdx] = true;
                tickModEntityBody(level, entity);
                if (!soloPost && !entity.isRemoved()
                        && ServerThreadOwnerPhase.dispatchWorkerPost(entity)) {
                    state.workerPostRan[unitIdx] = true;
                }
            } catch (Throwable thrown) {
                if (ModWaveScope.unwrapCrossIslandWrite(thrown) == null
                        && OwnerReadDemand.unwrapColdChunkPending(thrown) == null) {
                    EntityAdmissionPolicy.quarantineOnWorkerFailure(entity, thrown);
                }
                throw thrown;
            } finally {
                OwnerWorkerSideEffects fx = OwnerWorkerSideEffects.unbind(priorFx);
                if (fx != null) {
                    state.sideEffects[unitIdx] = fx;
                    state.anyFx.set(true);
                }
                if (entity.portalProcess != null) {
                    state.anyPortal.set(true);
                }
                boolean needsHostPost = !soloPost && !entity.isRemoved()
                    && (!state.workerPostRan[unitIdx] || ServerThreadOwnerPhase.hasHostPostListeners());
                if (fx != null || entity.portalProcess != null || needsHostPost) {
                    MacroRegionParTracker pt = state.parTracker;
                    if (pt != null) {
                        pt.markChunkDirty(preChunkX, preChunkZ);
                        int postChunkX = entity.getBlockX() >> 4;
                        int postChunkZ = entity.getBlockZ() >> 4;
                        if (postChunkX != preChunkX || postChunkZ != preChunkZ) {
                            pt.markChunkDirty(postChunkX, postChunkZ);
                        }
                    }
                }
                OwnerRandomContext.exit();
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
            }
        } else {
            if (workerPreNeeded
                    && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(entity) || entity.isRemoved())) {
                state.workerPreCanceled[unitIdx] = true;
                return;
            }
            state.unitExecuted[unitIdx] = true;
            tickModEntityBody(level, entity);
            if (entity.portalProcess != null) {
                state.anyPortal.set(true);
            }
        }
    }

    /** Separates L1_5/L2 bounded entity units from L1_LANE units before union-find partitioning so
     * world-spanning L1_LANE classes cannot bridge distant bounded entity islands into one giant island. */
    static SeparatedEntityWaves prepareSeparatedEntityWaves(String worldId,
                                                            List<ModTopologyWaveRuntime.WorkUnit> units) {
        if (units == null || units.isEmpty()) {
            return new SeparatedEntityWaves(null, null);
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
        if (!hasBounded || !hasLane) {
            return new SeparatedEntityWaves(ModTopologyWaveRuntime.prepareWave(worldId, units), null);
        }
        List<ModTopologyWaveRuntime.WorkUnit> boundedUnits = new ArrayList<>(units.size());
        List<ModTopologyWaveRuntime.WorkUnit> laneUnits = new ArrayList<>(units.size() / 4 + 4);
        for (int i = 0, n = units.size(); i < n; i++) {
            ModTopologyWaveRuntime.WorkUnit u = units.get(i);
            if (u.tier() == ModDomain.Tier.L1_LANE) {
                laneUnits.add(u);
            } else {
                boundedUnits.add(u);
            }
        }
        ModTopologyWaveRuntime.PreparedWave boundedWave =
            ModTopologyWaveRuntime.prepareWave(worldId, boundedUnits);
        ModTopologyWaveRuntime.PreparedWave laneWave =
            ModTopologyWaveRuntime.prepareWave(worldId, laneUnits);
        return new SeparatedEntityWaves(boundedWave, laneWave);
    }

    private static boolean isChunkDisjointFromModWaves(long chunkKey,
                                                       ModTopologyWaveRuntime.PreparedWave preparedModWave,
                                                       ModTopologyWaveRuntime.PreparedWave preparedLaneWave) {
        return (preparedModWave == null || !preparedModWave.ownsChunkWithinRadius(chunkKey, 1))
            && (preparedLaneWave == null || !preparedLaneWave.ownsChunkWithinRadius(chunkKey, 1));
    }

    /** Partitions {@code parallelArr[0..pOut)} in place so entries separated by at least 1 buffer chunk
     * from both {@code preparedModWave} and {@code preparedLaneWave} occupy {@code [0..disjointCount)}. */
    private static int partitionDisjointVanilla(Entity[] parallelArr, byte[] parallelRegionOf,
                                                boolean[] resetNoAction,
                                                boolean[] inactiveTickFlags, int pOut,
                                                ModTopologyWaveRuntime.PreparedWave preparedModWave,
                                                ModTopologyWaveRuntime.PreparedWave preparedLaneWave) {
        if (preparedModWave == null && preparedLaneWave == null) {
            return pOut;
        }
        int write = 0;
        for (int i = 0; i < pOut; i++) {
            Entity e = parallelArr[i];
            long ck = ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4);
            if (isChunkDisjointFromModWaves(ck, preparedModWave, preparedLaneWave)) {
                if (i != write) {
                    Entity tmpE = parallelArr[write];
                    parallelArr[write] = e;
                    parallelArr[i] = tmpE;
                    if (parallelRegionOf != null) {
                        byte tmpReg = parallelRegionOf[write];
                        parallelRegionOf[write] = parallelRegionOf[i];
                        parallelRegionOf[i] = tmpReg;
                    }
                    if (resetNoAction != null) {
                        boolean tmpR = resetNoAction[write];
                        resetNoAction[write] = resetNoAction[i];
                        resetNoAction[i] = tmpR;
                    }
                    if (inactiveTickFlags != null) {
                        boolean tmpI = inactiveTickFlags[write];
                        inactiveTickFlags[write] = inactiveTickFlags[i];
                        inactiveTickFlags[i] = tmpI;
                    }
                }
                write++;
            }
        }
        return write;
    }

    private static void flushUnifiedModSideEffectsOnHost(PreparedWave wave, UnifiedModLaunch launch) {
        int mCount = launch.modEntities.size();
        if (mCount == 0) {
            return;
        }
        boolean[] executed = launch.modUnitExecuted;
        int executedCount = 0;
        for (int i = 0; i < mCount; i++) {
            if (executed == null || executed[i]) {
                executedCount++;
            }
        }
        if (executedCount > 0) {
            BATCH_ENTITIES_PARALLEL.addAndGet(executedCount);
        }
        if (launch.modAnyFx.get()) {
            for (int i = 0; i < mCount; i++) {
                OwnerWorkerSideEffects fx = launch.modSideEffects[i];
                if (fx != null) {
                    fx.flushOnServerThread();
                }
            }
        }
        if (wave.soloPost) {
            if (executedCount > 0) {
                ServerThreadOwnerPhase.recordRegionBatchPostCount(executedCount);
            }
        } else {
            boolean hostPostNeeded = ServerThreadOwnerPhase.hasHostPostListeners();
            boolean[] modCanceled = launch.modWorkerPreCanceled;
            int skippedHost = 0;
            for (int i = 0; i < mCount; i++) {
                if ((executed != null && !executed[i]) || (modCanceled != null && modCanceled[i])) {
                    continue;
                }
                Entity entity = launch.modEntities.get(i);
                if (!entity.isRemoved()) {
                    if (launch.modWorkerPostRan[i]) {
                        if (hostPostNeeded) {
                            ServerThreadOwnerPhase.dispatchRegionBatchHostOnlyPost(entity);
                        } else {
                            skippedHost++;
                        }
                    } else {
                        ServerThreadOwnerPhase.dispatchRegionBatchPost(entity);
                    }
                }
            }
            if (skippedHost > 0) {
                ServerThreadOwnerPhase.recordRegionBatchPostCount(skippedHost);
            }
        }
        if (launch.modAnyPortal.get()) {
            for (int i = 0; i < mCount; i++) {
                if (executed != null && !executed[i]) {
                    continue;
                }
                Entity entity = launch.modEntities.get(i);
                if (entity.portalProcess != null && !entity.isRemoved()) {
                    ((EntityBridge) entity).bridge$postTick();
                }
            }
        }
    }

    /** Executes remaining host-serial entities, extracting spatially disjoint ServerPlayers onto
     * WorkerPool with exact EntityTickEvent.Pre/Post semantics while overlapping disjoint host entities. */
    private static void runHostSerialWithParallelPlayers(PreparedWave wave, List<Entity> hostSerial,
                                                         Consumer<Entity> vanillaTickAction) {
        int hn = hostSerial.size();
        boolean canDispatchPlayerEvents = (wave.soloPre && wave.soloPost)
            || ServerThreadOwnerPhase.hasPreAndPostDispatchers();
        List<net.minecraft.server.level.ServerPlayer> parallelPlayers = null;
        List<Entity> otherSerial = null;
        if (hn >= 2 && canDispatchPlayerEvents) {
            boolean foodListeners = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .hasFoodOrRegainListeners();
            for (int i = 0; i < hn; i++) {
                Entity e = hostSerial.get(i);
                if (e == null || e.isRemoved()) {
                    continue;
                }
                if (e instanceof net.minecraft.server.level.ServerPlayer sp
                        && isParallelPlayerEntityTickEligible(sp, foodListeners)) {
                    if (parallelPlayers == null) {
                        parallelPlayers = new ArrayList<>(8);
                    }
                    parallelPlayers.add(sp);
                } else {
                    if (otherSerial == null) {
                        otherSerial = new ArrayList<>(hn);
                    }
                    otherSerial.add(e);
                }
            }
        }
        if (parallelPlayers != null && parallelPlayers.size() >= 2
                && io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasDisjointPlayerClusters(parallelPlayers)) {
            List<Entity> overlapOthers = null;
            List<Entity> postOthers = otherSerial;
            if (otherSerial != null && !otherSerial.isEmpty()) {
                it.unimi.dsi.fastutil.longs.LongOpenHashSet playerChunks =
                    collectEntityChunks(null, 0, new ArrayList<>(parallelPlayers));
                List<Entity> disjoint = null;
                List<Entity> nearby = null;
                for (int i = 0, on = otherSerial.size(); i < on; i++) {
                    Entity oe = otherSerial.get(i);
                    long ck = ChunkPos.asLong(oe.getBlockX() >> 4, oe.getBlockZ() >> 4);
                    if (!chunkSetWithinRadius(playerChunks, ck, 2)) {
                        if (disjoint == null) {
                            disjoint = new ArrayList<>(8);
                        }
                        disjoint.add(oe);
                    } else {
                        if (nearby == null) {
                            nearby = new ArrayList<>(8);
                        }
                        nearby.add(oe);
                    }
                }
                if (disjoint != null && !disjoint.isEmpty()) {
                    overlapOthers = disjoint;
                    postOthers = nearby;
                }
            }
            String hostWorldId = wave.level.dimension().location().toString();
            long hostTickSeq = wave.serverTick;
            Runnable hostOverlap = null;
            if (overlapOthers != null) {
                final List<Entity> overlapList = overlapOthers;
                hostOverlap = () -> {
                    boolean hostBudget = RegionBudgetScheduler.isGlobalPressureLatched(hostWorldId);
                    int ran = 0;
                    for (int i = 0, on = overlapList.size(); i < on; i++) {
                        Entity e = overlapList.get(i);
                        if (!e.isRemoved()) {
                            if (runHostSerialEntityWithBudget(hostWorldId, hostTickSeq, hostBudget, e, vanillaTickAction)) {
                                ran++;
                            }
                        }
                        if ((i & 1) == 1) {
                            OwnerReadDemand.service();
                            OwnerHostEventDispatch.service();
                            ServerThreadOwnerPhase.drainWorkerSupportQueueIfHost();
                        }
                    }
                    if (ran > 0) {
                        BATCH_ENTITIES_SERIAL.addAndGet(ran);
                    }
                };
            }
            runParallelPlayersWithEvents(wave, parallelPlayers, hostOverlap, vanillaTickAction);
            if (postOthers != null && !postOthers.isEmpty()) {
                boolean hostBudget = RegionBudgetScheduler.isGlobalPressureLatched(hostWorldId);
                int ran = 0;
                for (int i = 0, pn = postOthers.size(); i < pn; i++) {
                    Entity e = postOthers.get(i);
                    if (!e.isRemoved()) {
                        if (runHostSerialEntityWithBudget(hostWorldId, hostTickSeq, hostBudget, e, vanillaTickAction)) {
                            ran++;
                        }
                    }
                }
                if (ran > 0) {
                    BATCH_ENTITIES_SERIAL.addAndGet(ran);
                }
            }
            return;
        }
        String hostWorldId = wave.level.dimension().location().toString();
        long hostTickSeq = wave.serverTick;
        boolean hostBudget = RegionBudgetScheduler.isGlobalPressureLatched(hostWorldId);
        int ran = 0;
        for (int i = 0; i < hn; i++) {
            Entity e = hostSerial.get(i);
            if (e != null && !e.isRemoved()) {
                if (runHostSerialEntityWithBudget(hostWorldId, hostTickSeq, hostBudget, e, vanillaTickAction)) {
                    ran++;
                }
            }
        }
        if (ran > 0) {
            BATCH_ENTITIES_SERIAL.addAndGet(ran);
        }
    }

    private static final ClassValue<Boolean> EXEMPT_HOST_MAIN_ENTITY_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            if (name.startsWith("net.minecraft.")
                    || name.startsWith("com.simibubi.create.content.contraptions.")
                    || name.contains("Contraption")) {
                return Boolean.TRUE;
            }
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                String cn = cur.getName();
                if (cn.equals("com.simibubi.create.content.contraptions.AbstractContraptionEntity")
                        || cn.startsWith("com.simibubi.create.content.contraptions.")) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
    };

    /** Returns true for vanilla mobs eligible for overloaded-sector striding under severe pressure;
     * unconditionally exempts Players, Villagers/AbstractVillagers, Bosses, active Raiders,
     * vehicles, projectiles, items, burning/hurt mobs, and custom-named entities. */
    static boolean isVanillaBudgetSliceableMob(Entity e) {
        if (!(e instanceof Mob mob)) {
            return false;
        }
        if (e instanceof Player
                || e instanceof net.minecraft.world.entity.npc.AbstractVillager
                || e instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                || e instanceof net.minecraft.world.entity.boss.wither.WitherBoss
                || e instanceof net.minecraft.world.entity.monster.warden.Warden
                || e instanceof net.minecraft.world.entity.vehicle.VehicleEntity) {
            return false;
        }
        if (e instanceof net.minecraft.world.entity.raid.Raider raider && raider.hasActiveRaid()) {
            return false;
        }
        return !e.isVehicle() && !e.isPassenger() && e.portalProcess == null
            && mob.hurtTime == 0 && !e.isOnFire() && !e.hasCustomName();
    }

    /** Returns true for entities that must never be skipped by DOMAIN_HOST_MAIN budgeting:
     * all vanilla entities, all Create contraptions/trains, bosses, projectiles, items,
     * vehicles/passengers, portal users, hurt living entities, and custom-named entities. */
    static boolean isExemptHostMainEntity(Entity e) {
        if (e == null || e instanceof Player
                || e instanceof net.minecraft.world.entity.projectile.Projectile
                || e instanceof net.minecraft.world.entity.item.ItemEntity
                || e instanceof net.minecraft.world.entity.ExperienceOrb
                || e instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                || e instanceof net.minecraft.world.entity.boss.wither.WitherBoss
                || e instanceof net.minecraft.world.entity.monster.warden.Warden) {
            return true;
        }
        if (EXEMPT_HOST_MAIN_ENTITY_CLASS.get(e.getClass())) {
            return true;
        }
        if (e.isVehicle() || e.isPassenger() || e.portalProcess != null || e.hasCustomName()) {
            return true;
        }
        if (e instanceof LivingEntity le && le.hurtTime > 0) {
            return true;
        }
        return e.level() != null && !e.canChangeDimensions(e.level(), e.level());
    }

    private static boolean runHostSerialEntityWithBudget(String worldId, long tickSeq,
                                                         boolean hostBudget, Entity entity,
                                                         Consumer<Entity> vanillaTickAction) {
        if (!hostBudget || isExemptHostMainEntity(entity)) {
            vanillaTickAction.accept(entity);
            return true;
        }
        long sectorKey = RegionBudgetScheduler.sectorKeyOfChunk(
            ChunkPos.asLong(entity.getBlockX() >> 4, entity.getBlockZ() >> 4));
        String label = entity.getClass().getSimpleName();
        if (!RegionBudgetScheduler.tryAdmitHostMainUnit(worldId, tickSeq, sectorKey, label)) {
            return false;
        }
        long t0 = System.nanoTime();
        try {
            vanillaTickAction.accept(entity);
        } finally {
            RegionBudgetScheduler.recordHostMainUnitElapsed(
                worldId, tickSeq, sectorKey, label, System.nanoTime() - t0);
        }
        return true;
    }

    private static void runParallelPlayersWithEvents(PreparedWave wave,
                                                     List<net.minecraft.server.level.ServerPlayer> candidates,
                                                     Runnable hostOverlap,
                                                     Consumer<Entity> vanillaTickAction) {
        List<net.minecraft.server.level.ServerPlayer> active = candidates;
        if (!wave.soloPre) {
            active = new ArrayList<>(candidates.size());
            for (int i = 0, n = candidates.size(); i < n; i++) {
                net.minecraft.server.level.ServerPlayer sp = candidates.get(i);
                if (!sp.isRemoved() && ServerThreadOwnerPhase.dispatchRegionBatchPreAllowed(sp) && !sp.isRemoved()) {
                    active.add(sp);
                }
            }
        } else {
            ServerThreadOwnerPhase.recordRegionBatchPreCount(candidates.size());
        }
        if (active.isEmpty()) {
            if (hostOverlap != null) {
                hostOverlap.run();
            }
            return;
        }
        int an = active.size();
        BATCH_ENTITIES_SERIAL.addAndGet(an);
        boolean[] workerOk = new boolean[an];
        io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
            .runParallelPlayerEntityTicks(active, vanillaTickAction::accept, hostOverlap, workerOk);
        if (wave.soloPost) {
            int okCount = 0;
            for (int i = 0; i < an; i++) {
                if (workerOk[i]) {
                    okCount++;
                }
            }
            if (okCount > 0) {
                ServerThreadOwnerPhase.recordRegionBatchPostCount(okCount);
            }
        } else {
            for (int i = 0; i < an; i++) {
                if (workerOk[i]) {
                    net.minecraft.server.level.ServerPlayer sp = active.get(i);
                    if (!sp.isRemoved()) {
                        ServerThreadOwnerPhase.dispatchRegionBatchPost(sp);
                    }
                }
            }
        }
    }

    static boolean chunkSetWithinRadius(it.unimi.dsi.fastutil.longs.LongOpenHashSet chunks,
                                        long centerChunk, int radius) {
        if (chunks == null || chunks.isEmpty()) {
            return false;
        }
        int cx = ChunkPos.getX(centerChunk);
        int cz = ChunkPos.getZ(centerChunk);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (chunks.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static long claimVanillaHead(AtomicLong deque, int conflictRootCount, int midThreshold,
                                         int fineThreshold, int bulkClaim) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1L;
            }
            int step;
            if (head < conflictRootCount) {
                step = 1;
            } else if (head < midThreshold) {
                step = bulkClaim;
            } else if (head < fineThreshold) {
                step = 4;
            } else {
                step = 1;
            }
            int end = Math.min(tail, head + step);
            long next = (((long) end) << 32) | (tail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return (((long) head) << 32) | (end & 0xFFFFFFFFL);
            }
        }
    }

    private static int claimVanillaTail(AtomicLong deque, int conflictRootCount) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            int nextTail = tail - 1;
            if (nextTail < conflictRootCount && head < conflictRootCount) {
                return -1;
            }
            long next = (((long) head) << 32) | (nextTail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return nextTail;
            }
        }
    }

    static it.unimi.dsi.fastutil.longs.LongOpenHashSet collectEntityChunks(
            Entity[] arr, int count, List<Entity> extra) {
        int est = Math.min(256, Math.max(16, (count + (extra != null ? extra.size() : 0)) / 2));
        it.unimi.dsi.fastutil.longs.LongOpenHashSet chunks =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet(est);
        if (arr != null) {
            for (int i = 0; i < count; i++) {
                Entity e = arr[i];
                if (e != null && !e.isRemoved()) {
                    addEntityChunksWithMargin(chunks, e);
                }
            }
        }
        if (extra != null) {
            for (int i = 0, n = extra.size(); i < n; i++) {
                Entity e = extra.get(i);
                if (e != null && !e.isRemoved()) {
                    addEntityChunksWithMargin(chunks, e);
                }
            }
        }
        return chunks;
    }

    /** Records an entity's current chunk plus any neighbor chunks it can enter during one tick
     * when near a chunk boundary or moving quickly, preventing Tier-A BE overlaps on crossing. */
    private static void addEntityChunksWithMargin(it.unimi.dsi.fastutil.longs.LongOpenHashSet chunks, Entity e) {
        int bx = e.getBlockX();
        int bz = e.getBlockZ();
        int cx = bx >> 4;
        int cz = bz >> 4;
        chunks.add(ChunkPos.asLong(cx, cz));
        int lx = bx & 15;
        int lz = bz & 15;
        int dx = lx <= 2 ? -1 : (lx >= 13 ? 1 : 0);
        int dz = lz <= 2 ? -1 : (lz >= 13 ? 1 : 0);
        net.minecraft.world.phys.Vec3 vel = e.getDeltaMovement();
        if (vel != null) {
            if (dx == 0 && Math.abs(vel.x) > 0.25D) {
                int nextCx = ((int) Math.floor(e.getX() + vel.x * 2.0D)) >> 4;
                if (nextCx != cx) {
                    dx = Integer.compare(nextCx, cx);
                }
            }
            if (dz == 0 && Math.abs(vel.z) > 0.25D) {
                int nextCz = ((int) Math.floor(e.getZ() + vel.z * 2.0D)) >> 4;
                if (nextCz != cz) {
                    dz = Integer.compare(nextCz, cz);
                }
            }
        }
        if (dx != 0) {
            chunks.add(ChunkPos.asLong(cx + dx, cz));
        }
        if (dz != 0) {
            chunks.add(ChunkPos.asLong(cx, cz + dz));
        }
        if (dx != 0 && dz != 0) {
            chunks.add(ChunkPos.asLong(cx + dx, cz + dz));
        }
    }

    /** Builds vanilla entity clusters for the unified Entity DAG: each conflict component
     * (size > 1) stays in strictly ascending seat order (valid topological order of the forward
     * partition DAG), while independent entities aggregate into <=32-entity 2x2-chunk buckets. */
    private static VanillaEntityCluster[] buildVanillaEntityClusters(
            Entity[] entities, int count, NativeWritePartitioner.Partition partition) {
        int[] compIds = partition.componentIds();
        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> compSeats = null;
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<it.unimi.dsi.fastutil.ints.IntArrayList> indepBuckets = null;
        for (int i = 0; i < count; i++) {
            if (partition.componentSize(i) > 1) {
                if (compSeats == null) {
                    compSeats = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(16);
                }
                int cid = compIds[i];
                var list = compSeats.get(cid);
                if (list == null) {
                    list = new it.unimi.dsi.fastutil.ints.IntArrayList(4);
                    compSeats.put(cid, list);
                }
                list.add(i);
            } else {
                if (indepBuckets == null) {
                    indepBuckets = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(32);
                }
                Entity e = entities[i];
                long bKey = ChunkPos.asLong(e.getBlockX() >> 5, e.getBlockZ() >> 5);
                var list = indepBuckets.get(bKey);
                if (list == null) {
                    list = new it.unimi.dsi.fastutil.ints.IntArrayList(8);
                    indepBuckets.put(bKey, list);
                }
                list.add(i);
            }
        }
        List<VanillaEntityCluster> out = new ArrayList<>(32);
        it.unimi.dsi.fastutil.longs.LongOpenHashSet chunkScratch =
            new it.unimi.dsi.fastutil.longs.LongOpenHashSet(8);
        if (compSeats != null) {
            var it = compSeats.values().iterator();
            while (it.hasNext()) {
                var list = it.next();
                int[] seats = list.toIntArray();
                chunkScratch.clear();
                for (int k = 0; k < seats.length; k++) {
                    Entity e = entities[seats[k]];
                    chunkScratch.add(ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4));
                }
                out.add(new VanillaEntityCluster(seats, chunkScratch.toLongArray(), true));
            }
        }
        if (indepBuckets != null) {
            final int maxBucketSize = 32;
            var it = indepBuckets.values().iterator();
            while (it.hasNext()) {
                var list = it.next();
                int sz = list.size();
                for (int off = 0; off < sz; off += maxBucketSize) {
                    int len = Math.min(maxBucketSize, sz - off);
                    int[] seats = new int[len];
                    chunkScratch.clear();
                    for (int k = 0; k < len; k++) {
                        int s = list.getInt(off + k);
                        seats[k] = s;
                        Entity e = entities[s];
                        chunkScratch.add(ChunkPos.asLong(e.getBlockX() >> 4, e.getBlockZ() >> 4));
                    }
                    out.add(new VanillaEntityCluster(seats, chunkScratch.toLongArray(), false));
                }
            }
        }
        return out.toArray(new VanillaEntityCluster[0]);
    }

    /** Executes one {@link VanillaEntityCluster} inside an isolated worker scope so ModWaveScope
     * and OwnerUnitPermit/OwnerBodyMarker never leak across FlatDagScheduler chained nodes. */
    private static void executeVanillaEntityClusterOnWorker(
            ServerLevel level, String worldId, Entity[] entities,
            boolean[] resetNoAction, boolean[] inactiveTickFlags,
            boolean preAlreadyRan, boolean workerPreNeeded, boolean soloPost,
            NativeWritePartitioner.Partition partition, VanillaEntityCluster cluster,
            OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
            AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] failures,
            boolean[] workerPostRan, boolean[] workerPreCanceled,
            MacroRegionParTracker parTracker) {
        WorkerPool.PrtsWorkerThread wt =
            Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        boolean priorDemand = wt != null && wt.chunkDemandActive;
        boolean enteredPermit = !OwnerUnitPermit.authorized();
        boolean enteredBody = !OwnerBodyMarker.active();
        if (enteredPermit) {
            OwnerUnitPermit.enter(worldId);
            OwnerUnitPermit.bindLease("entity-region-batch:" + worldId);
        }
        if (enteredBody) {
            OwnerBodyMarker.enter();
        }
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        boolean compFailed = false;
        try {
            int[] seats = cluster.seats;
            for (int k = 0; k < seats.length; k++) {
                int cur = seats[k];
                Entity entity = entities[cur];
                int preChunkX = entity.getBlockX() >> 4;
                int preChunkZ = entity.getBlockZ() >> 4;
                boolean hadDirtySettlement = false;
                if ((!cluster.isConflictComponent || !compFailed) && !entity.isRemoved()) {
                    OwnerRandomContext.enter(level, entity, "entity");
                    OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(
                        entity, partition.memberIdsFor(cur));
                    try {
                        if (inactiveTickFlags != null && inactiveTickFlags[cur]) {
                            entity.tickCount++;
                            if (((EntityBridge) entity).bridge$forge$canUpdate()) {
                                ((io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange) entity)
                                    .bridge$inactiveTick();
                            }
                        } else {
                            if (!preAlreadyRan) {
                                if (resetNoAction != null && resetNoAction[cur] && entity instanceof Mob mob) {
                                    mob.setNoActionTime(0);
                                }
                                entity.setOldPosAndRot();
                                entity.tickCount++;
                            }
                            if (workerPreNeeded
                                    && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(entity)
                                        || entity.isRemoved())) {
                                workerPreCanceled[cur] = true;
                            } else {
                                entity.tick();
                                if (!soloPost && !entity.isRemoved()) {
                                    if (ServerThreadOwnerPhase.dispatchWorkerPost(entity)) {
                                        workerPostRan[cur] = true;
                                    } else {
                                        hadDirtySettlement = true;
                                    }
                                }
                            }
                        }
                    } catch (OwnerReadDemand.ColdChunkPendingSignal ignored) {
                        // Cold chunk read deferred without blocking host; skip this tick step cleanly.
                    } catch (Throwable thrown) {
                        if (OwnerReadDemand.unwrapColdChunkPending(thrown) == null) {
                            failures[cur] = thrown;
                            anyFailure.set(true);
                            compFailed = true;
                            hadDirtySettlement = true;
                        }
                    } finally {
                        OwnerWorkerSideEffects fx = OwnerWorkerSideEffects.unbind(priorFx);
                        if (fx != null) {
                            sideEffects[cur] = fx;
                            hadDirtySettlement = true;
                            int word = cur >>> 6;
                            long mask = 1L << (cur & 63);
                            long prevBits;
                            do {
                                prevBits = fxBits.get(word);
                            } while ((prevBits & mask) == 0L
                                && !fxBits.compareAndSet(word, prevBits, prevBits | mask));
                        }
                        if (entity.portalProcess != null) {
                            anyPortal.set(true);
                            hadDirtySettlement = true;
                        }
                        io.izzel.arclight.common.mod.util.ArclightCaptures.resetCurrentWorkerFrame();
                        OwnerRandomContext.exit();
                    }
                }
                if (parTracker != null) {
                    if (hadDirtySettlement) {
                        int postChunkX = entity.getBlockX() >> 4;
                        int postChunkZ = entity.getBlockZ() >> 4;
                        if (postChunkX != preChunkX || postChunkZ != preChunkZ) {
                            parTracker.markChunkDirty(postChunkX, postChunkZ);
                        }
                    }
                    parTracker.onEntityComplete(cur, hadDirtySettlement);
                }
            }
        } finally {
            if (wt != null) {
                wt.chunkDemandActive = priorDemand;
                wt.clearChunkCache();
            }
            if (enteredBody) {
                OwnerBodyMarker.exit();
            }
            if (enteredPermit) {
                OwnerUnitPermit.exit();
            }
        }
    }

    /** Tracks per-macro-region parallel entity worker completion and dirty host-settlement gates.
     * Worker-side early BE DAG par-gate release is permitted ONLY for clean macro-regions with
     * zero border entities, zero pending ModWaveScope flushes, zero OwnerWorkerSideEffects, zero
     * portalProcess, and zero host-post listeners. */
    static final class MacroRegionParTracker {
        final RegionTopology.MacroRegionSnapshot snapshot;
        final int macroCount;
        final byte[] entityRegion;
        final java.util.concurrent.atomic.AtomicIntegerArray remaining;
        final long modRegionMask;
        final long borderProtectedMask;
        final AtomicLong dirtySettlementMask;
        final long[] boundedIslandMacroMask;
        final long[] laneIslandMacroMask;
        final AtomicLong readyRegions = new AtomicLong();
        volatile RegionTickDagRuntime.PreLaunchedBeDag attachedDag;

        private MacroRegionParTracker(RegionTopology.MacroRegionSnapshot snapshot, int macroCount,
                                      byte[] entityRegion,
                                      java.util.concurrent.atomic.AtomicIntegerArray remaining,
                                      long modRegionMask,
                                      long borderProtectedMask,
                                      long initialDirtyMask,
                                      long[] boundedIslandMacroMask,
                                      long[] laneIslandMacroMask,
                                      RegionTickDagRuntime.PreLaunchedBeDag attachedDag) {
            this.snapshot = snapshot;
            this.macroCount = macroCount;
            this.entityRegion = entityRegion;
            this.remaining = remaining;
            this.modRegionMask = modRegionMask;
            this.borderProtectedMask = borderProtectedMask;
            this.dirtySettlementMask = new AtomicLong(borderProtectedMask | initialDirtyMask);
            this.boundedIslandMacroMask = boundedIslandMacroMask;
            this.laneIslandMacroMask = laneIslandMacroMask;
            this.attachedDag = attachedDag;
        }

        static MacroRegionParTracker create(String worldId, Entity[] parallelArr, int pOut,
                                            List<Entity> modEntities,
                                            RegionTopology.MacroRegionSnapshot preSnap,
                                            byte[] preRegions) {
            RegionTopology.MacroRegionSnapshot snap = RegionTopologyWiring.snapshot(worldId);
            if (snap == null || snap.regionCount() < 2) {
                return null;
            }
            return build(snap, Math.min(snap.regionCount(), 64), parallelArr, pOut, modEntities, null,
                snap == preSnap ? preRegions : null);
        }

        static MacroRegionParTracker createForUnifiedDag(
                String worldId, Entity[] parallelArr, int pOut,
                ModTopologyWaveRuntime.PreparedWave boundedWave,
                ModTopologyWaveRuntime.PreparedWave laneWave,
                RegionTopology.MacroRegionSnapshot preSnap,
                byte[] preRegions,
                boolean hostPostBlocksEarlyBe) {
            RegionTopology.MacroRegionSnapshot snap = RegionTopologyWiring.snapshot(worldId);
            if (snap == null || snap.regionCount() < 2) {
                return null;
            }
            return buildForUnifiedDag(snap, Math.min(snap.regionCount(), 64), parallelArr, pOut,
                boundedWave, laneWave, snap == preSnap ? preRegions : null, hostPostBlocksEarlyBe);
        }

        static MacroRegionParTracker buildForUnifiedDag(
                RegionTopology.MacroRegionSnapshot snap, int macroCount,
                Entity[] parallelArr, int pOut,
                ModTopologyWaveRuntime.PreparedWave boundedWave,
                ModTopologyWaveRuntime.PreparedWave laneWave,
                byte[] preRegions, boolean hostPostBlocksEarlyBe) {
            byte[] regions = new byte[pOut];
            java.util.concurrent.atomic.AtomicIntegerArray rem =
                new java.util.concurrent.atomic.AtomicIntegerArray(macroCount);
            long borderMask = 0L;
            boolean usePre = preRegions != null && preRegions.length >= pOut;
            for (int i = 0; i < pOut; i++) {
                Entity e = parallelArr[i];
                if (e == null || e.isRemoved()) {
                    regions[i] = -1;
                    continue;
                }
                int r = usePre ? preRegions[i]
                    : snap.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
                if (r >= 0 && r < macroCount) {
                    regions[i] = (byte) r;
                    rem.incrementAndGet(r);
                } else {
                    regions[i] = -1;
                    borderMask |= adjacentRegionsMask(snap, macroCount,
                        e.getBlockX() >> 4, e.getBlockZ() >> 4);
                }
            }
            long modMask = 0L;
            int bn = boundedWave != null ? boundedWave.islandCount() : 0;
            long[] bMasks = bn > 0 ? new long[bn] : null;
            if (bn > 0) {
                ModTopologyWaveRuntime.SuperIsland[] bIslands = boundedWave.islands();
                for (int i = 0; i < bn; i++) {
                    long m = 0L;
                    var it = bIslands[i].footprintChunks().iterator();
                    while (it.hasNext()) {
                        long ck = it.nextLong();
                        int cx = ChunkPos.getX(ck);
                        int cz = ChunkPos.getZ(ck);
                        int r = snap.macroRegionOf(cx, cz);
                        if (r >= 0 && r < macroCount) {
                            m |= (1L << r);
                        } else {
                            borderMask |= adjacentRegionsMask(snap, macroCount, cx, cz);
                        }
                    }
                    bMasks[i] = m;
                    modMask |= m;
                    long bits = m;
                    while (bits != 0L) {
                        int r = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        rem.incrementAndGet(r);
                    }
                }
            }
            int ln = laneWave != null ? laneWave.islandCount() : 0;
            long[] lMasks = ln > 0 ? new long[ln] : null;
            if (ln > 0) {
                ModTopologyWaveRuntime.SuperIsland[] lIslands = laneWave.islands();
                for (int i = 0; i < ln; i++) {
                    long m = 0L;
                    var it = lIslands[i].footprintChunks().iterator();
                    while (it.hasNext()) {
                        long ck = it.nextLong();
                        int cx = ChunkPos.getX(ck);
                        int cz = ChunkPos.getZ(ck);
                        int r = snap.macroRegionOf(cx, cz);
                        if (r >= 0 && r < macroCount) {
                            m |= (1L << r);
                        } else {
                            borderMask |= adjacentRegionsMask(snap, macroCount, cx, cz);
                        }
                    }
                    lMasks[i] = m;
                    modMask |= m;
                    long bits = m;
                    while (bits != 0L) {
                        int r = Long.numberOfTrailingZeros(bits);
                        bits &= bits - 1L;
                        rem.incrementAndGet(r);
                    }
                }
            }
            long allMacroBits = macroCount >= 64 ? -1L : ((1L << macroCount) - 1L);
            long initialDirty = hostPostBlocksEarlyBe ? allMacroBits : 0L;
            return new MacroRegionParTracker(snap, macroCount, regions, rem, modMask, borderMask,
                initialDirty, bMasks, lMasks, null);
        }

        static MacroRegionParTracker createForDag(RegionTickDagRuntime.PreLaunchedBeDag dag,
                                                  Entity[] parallelArr, int pOut,
                                                  List<Entity> modEntities,
                                                  RegionTopology.MacroRegionSnapshot preSnap,
                                                  byte[] preRegions) {
            RegionTopology.MacroRegionSnapshot snap = dag.macroRegionSnapshot();
            int macroCount = dag.macroRegionGateCount();
            if (snap == null || macroCount < 2) {
                return null;
            }
            return build(snap, macroCount, parallelArr, pOut, modEntities, dag,
                snap == preSnap ? preRegions : null);
        }

        private static MacroRegionParTracker build(RegionTopology.MacroRegionSnapshot snap,
                                                   int macroCount, Entity[] parallelArr, int pOut,
                                                   List<Entity> modEntities,
                                                   RegionTickDagRuntime.PreLaunchedBeDag dag,
                                                   byte[] preRegions) {
            byte[] regions = new byte[pOut];
            java.util.concurrent.atomic.AtomicIntegerArray rem =
                new java.util.concurrent.atomic.AtomicIntegerArray(macroCount);
            long borderMask = 0L;
            boolean usePre = preRegions != null && preRegions.length >= pOut;
            for (int i = 0; i < pOut; i++) {
                Entity e = parallelArr[i];
                if (e == null || e.isRemoved()) {
                    regions[i] = -1;
                    continue;
                }
                int r = usePre ? preRegions[i]
                    : snap.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
                if (r >= 0 && r < macroCount) {
                    regions[i] = (byte) r;
                    rem.incrementAndGet(r);
                } else {
                    regions[i] = -1;
                    borderMask |= adjacentRegionsMask(snap, macroCount,
                        e.getBlockX() >> 4, e.getBlockZ() >> 4);
                }
            }
            long modMask = 0L;
            if (modEntities != null) {
                for (int i = 0, n = modEntities.size(); i < n; i++) {
                    Entity e = modEntities.get(i);
                    if (e != null && !e.isRemoved()) {
                        int cx = e.getBlockX() >> 4;
                        int cz = e.getBlockZ() >> 4;
                        int r = snap.macroRegionOf(cx, cz);
                        if (r >= 0 && r < macroCount) {
                            modMask |= (1L << r);
                        } else {
                            borderMask |= adjacentRegionsMask(snap, macroCount, cx, cz);
                        }
                    }
                }
                long bits = modMask;
                while (bits != 0L) {
                    int r = Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    rem.incrementAndGet(r);
                }
            }
            long allMacroBits = macroCount >= 64 ? -1L : ((1L << macroCount) - 1L);
            return new MacroRegionParTracker(snap, macroCount, regions, rem, modMask, borderMask,
                allMacroBits, null, null, dag);
        }

        private static long adjacentRegionsMask(RegionTopology.MacroRegionSnapshot snap,
                                                int macroCount, int cx, int cz) {
            long mask = 0L;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int nr = snap.macroRegionOf(cx + dx, cz + dz);
                    if (nr >= 0 && nr < macroCount) {
                        mask |= (1L << nr);
                    }
                }
            }
            return mask;
        }

        void attachDag(RegionTickDagRuntime.PreLaunchedBeDag dag) {
            if (dag == null || dag.macroRegionSnapshot() != snapshot || dag.macroRegionGateCount() != macroCount) {
                return;
            }
            this.attachedDag = dag;
            long ready = readyRegions.get();
            long dirty = borderProtectedMask | dirtySettlementMask.get();
            long releasable = ready & ~dirty;
            while (releasable != 0L) {
                int r = Long.numberOfTrailingZeros(releasable);
                releasable &= releasable - 1L;
                dag.releaseMacroRegionParGate(r);
            }
        }

        void markChunkDirty(int cx, int cz) {
            int r = snapshot.macroRegionOf(cx, cz);
            if (r >= 0 && r < macroCount) {
                markMacroMaskDirty(1L << r);
            } else {
                markMacroMaskDirty(adjacentRegionsMask(snapshot, macroCount, cx, cz));
            }
        }

        void markMacroMaskDirty(long mask) {
            if (mask == 0L) {
                return;
            }
            long prev;
            do {
                prev = dirtySettlementMask.get();
                if ((prev & mask) == mask) {
                    return;
                }
            } while (!dirtySettlementMask.compareAndSet(prev, prev | mask));
        }

        void onEntityComplete(int globalIdx) {
            onEntityComplete(globalIdx, true);
        }

        void onEntityComplete(int globalIdx, boolean hadDirtySettlement) {
            if (globalIdx < 0 || globalIdx >= entityRegion.length) {
                return;
            }
            int r = entityRegion[globalIdx];
            if (r < 0) {
                return;
            }
            if (hadDirtySettlement) {
                markMacroMaskDirty(1L << r);
            }
            if (remaining.decrementAndGet(r) == 0) {
                signalReady(r);
            }
        }

        void onModIslandComplete(boolean isLane, int islandIdx, boolean hadDirtySettlement) {
            long[] masks = isLane ? laneIslandMacroMask : boundedIslandMacroMask;
            if (masks == null || islandIdx < 0 || islandIdx >= masks.length) {
                return;
            }
            long mask = masks[islandIdx];
            if (mask == 0L) {
                return;
            }
            if (hadDirtySettlement) {
                markMacroMaskDirty(mask);
            }
            long bits = mask;
            while (bits != 0L) {
                int r = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                if (remaining.decrementAndGet(r) == 0) {
                    signalReady(r);
                }
            }
        }

        void onModEntitiesComplete() {
            long bits = modRegionMask;
            while (bits != 0L) {
                int r = Long.numberOfTrailingZeros(bits);
                bits &= bits - 1L;
                if (remaining.decrementAndGet(r) == 0) {
                    signalReady(r);
                }
            }
        }

        private void signalReady(int r) {
            long bit = 1L << r;
            if (((borderProtectedMask | dirtySettlementMask.get()) & bit) != 0L) {
                return;
            }
            long prev;
            do {
                prev = readyRegions.get();
            } while ((prev & bit) == 0L && !readyRegions.compareAndSet(prev, prev | bit));
            RegionTickDagRuntime.PreLaunchedBeDag dag = this.attachedDag;
            if (dag != null && ((borderProtectedMask | dirtySettlementMask.get()) & bit) == 0L) {
                dag.releaseMacroRegionParGate(r);
            }
        }
    }

    private static void releaseCompletedHostOverlapMacroRegions(String worldId,
                                                                List<Entity> finishedHost,
                                                                List<Entity> deferredHost) {
        RegionTickDagRuntime.PreLaunchedBeDag dag = RegionTickDagRuntime.peekActiveBeDag(worldId);
        if (dag == null || dag.macroRegionGateCount() < 2) {
            return;
        }
        RegionTopology.MacroRegionSnapshot snap = dag.macroRegionSnapshot();
        int macroCount = dag.macroRegionGateCount();
        long finishedMask = 0L;
        for (int i = 0, n = finishedHost.size(); i < n; i++) {
            Entity e = finishedHost.get(i);
            int r = snap.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
            if (r >= 0 && r < macroCount) {
                finishedMask |= (1L << r);
            }
        }
        if (finishedMask == 0L) {
            return;
        }
        long deferredMask = 0L;
        if (deferredHost != null) {
            for (int i = 0, n = deferredHost.size(); i < n; i++) {
                Entity e = deferredHost.get(i);
                int r = snap.macroRegionOf(e.getBlockX() >> 4, e.getBlockZ() >> 4);
                if (r >= 0 && r < macroCount) {
                    deferredMask |= (1L << r);
                }
            }
        }
        long releaseMask = finishedMask & ~deferredMask;
        while (releaseMask != 0L) {
            int r = Long.numberOfTrailingZeros(releaseMask);
            releaseMask &= releaseMask - 1L;
            dag.releaseMacroRegionHostGate(r);
        }
    }

    private static final class AsyncVanillaWaveHandle {
        private final CompletableFuture<Void> waveDone;
        private final java.util.function.BooleanSupplier vanillaStealer;
        private final long stealYieldNanos;
        private final Runnable copyBack;

        AsyncVanillaWaveHandle(CompletableFuture<Void> waveDone,
                               java.util.function.BooleanSupplier vanillaStealer,
                               long stealYieldNanos, Runnable copyBack) {
            this.waveDone = waveDone;
            this.vanillaStealer = vanillaStealer;
            this.stealYieldNanos = stealYieldNanos;
            this.copyBack = copyBack;
        }

        void await(ModTopologyWaveRuntime.ActiveWave[] modRef,
                   RegionTickDagRuntime.PreLaunchedBeDag[] beRef) {
            if (!waveDone.isDone()) {
                java.util.function.BooleanSupplier combined = vanillaStealer != null ? () -> {
                    if (vanillaStealer.getAsBoolean()) {
                        return true;
                    }
                    ModTopologyWaveRuntime.ActiveWave mw = modRef != null ? modRef[0] : null;
                    if (mw != null && mw.tryStealTailOnHost()) {
                        return true;
                    }
                    RegionTickDagRuntime.PreLaunchedBeDag dag = beRef != null ? beRef[0] : null;
                    return dag != null && dag.tryStealTailOnHost();
                } : null;
                io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                    waveDone, true, false, combined, stealYieldNanos, 0L);
            }
            if (copyBack != null) {
                copyBack.run();
            }
        }
    }

    private static AsyncVanillaWaveHandle launchParallelWaveAsync(
            ServerLevel level, Entity[] allEntities, boolean[] allResetNoAction,
            boolean[] allInactiveTickFlags, int offset, int count, WorkerPool pool,
            boolean preAlreadyRan, boolean workerPreNeeded, boolean soloPost,
            OwnerWorkerSideEffects[] allSideEffects, AtomicLongArray allFxBits,
            AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] allFailures,
            boolean[] allWorkerPostRan, boolean[] allWorkerPreCanceled,
            MacroRegionParTracker parTracker) {
        Entity[] entities = offset == 0 ? allEntities : Arrays.copyOfRange(allEntities, offset, offset + count);
        boolean[] resetNoAction = (offset == 0 || allResetNoAction == null)
            ? allResetNoAction : Arrays.copyOfRange(allResetNoAction, offset, offset + count);
        boolean[] inactiveTickFlags = (offset == 0 || allInactiveTickFlags == null)
            ? allInactiveTickFlags : Arrays.copyOfRange(allInactiveTickFlags, offset, offset + count);
        OwnerWorkerSideEffects[] sideEffects = offset == 0 ? allSideEffects : new OwnerWorkerSideEffects[count];
        AtomicLongArray fxBits = offset == 0 ? allFxBits : new AtomicLongArray((count + 63) >>> 6);
        Throwable[] failures = offset == 0 ? allFailures : new Throwable[count];
        boolean[] workerPostRan = offset == 0 ? allWorkerPostRan : new boolean[count];
        boolean[] workerPreCanceled = (offset == 0 || allWorkerPreCanceled == null)
            ? allWorkerPreCanceled : new boolean[count];

        NativeWritePartitioner.Partition partition =
            NativeWritePartitioner.partitionEntities(level, entities, count, pool);
        int[] inDegree = partition.inDegree();
        int[] succHead = partition.succHead();
        int[] succNext = partition.succNext();
        int[] succTarget = partition.succTarget();
        int[] compIds = partition.componentIds();

        AtomicInteger[] pendingDeps = new AtomicInteger[count];
        int[] readyBuf = new int[count];
        int readyCount = 0;
        for (int i = 0; i < count; i++) {
            int deg = inDegree[i];
            if (deg == 0) {
                readyBuf[readyCount++] = i;
            } else {
                pendingDeps[i] = new AtomicInteger(deg);
            }
        }
        int insert = 0;
        if (partition.conflictComponentCount() > 0 && readyCount > 1) {
            for (int r = 0; r < readyCount; r++) {
                int idx = readyBuf[r];
                if (partition.componentSize(idx) > 1) {
                    if (r != insert) {
                        readyBuf[r] = readyBuf[insert];
                        readyBuf[insert] = idx;
                    }
                    insert++;
                }
            }
            if (insert > 1) {
                sortConflictRootsLargestFirst(readyBuf, insert, partition);
            }
        }
        int indepCount = readyCount - insert;
        if (indepCount >= 64) {
            final int buckets = 1024;
            int[] counts = new int[buckets];
            int[] offsets = new int[buckets];
            int[] scratch = new int[indepCount];
            for (int r = insert; r < readyCount; r++) {
                Entity e = entities[readyBuf[r]];
                int b = (((e.getBlockX() >> 5) * 31) ^ (e.getBlockZ() >> 5)) & (buckets - 1);
                counts[b]++;
            }
            int acc = 0;
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c >= 8) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c >= 3 && c < 8) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c > 0 && c < 3) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int r = insert; r < readyCount; r++) {
                int idx = readyBuf[r];
                Entity e = entities[idx];
                int b = (((e.getBlockX() >> 5) * 31) ^ (e.getBlockZ() >> 5)) & (buckets - 1);
                scratch[offsets[b]++] = idx;
            }
            System.arraycopy(scratch, 0, readyBuf, insert, indepCount);
        }

        AtomicBoolean[] compFailed = partition.conflictComponentCount() > 0
            ? new AtomicBoolean[count] : null;
        if (compFailed != null) {
            for (int i = 0; i < count; i++) {
                int cid = compIds[i];
                if (compFailed[cid] == null) {
                    compFailed[cid] = new AtomicBoolean();
                }
            }
        }

        AtomicLong readyDeque = new AtomicLong(readyCount & 0xFFFFFFFFL);
        AtomicInteger remaining = new AtomicInteger(count);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int workerCount = Math.min(pool.count(), Math.max(1, readyCount));
        int bulkClaim = Math.min(24, Math.max(4, readyCount / Math.max(1, workerCount * 4)));
        int midThreshold = (readyCount * 3) / 4;
        int fineThreshold = (readyCount * 92) / 100;
        String worldId = level.dimension().location().toString();
        final int conflictRootCount = insert;

        Runnable workerBody = () -> {
            WorkerPool.PrtsWorkerThread wt =
                Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
            boolean priorDemand = wt != null && wt.chunkDemandActive;
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("entity-region-batch:" + worldId);
            }
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            if (wt != null) {
                wt.chunkDemandActive = true;
            }
            try {
                while (true) {
                    long range = claimVanillaHead(readyDeque, conflictRootCount, midThreshold,
                        fineThreshold, bulkClaim);
                    if (range < 0L) {
                        break;
                    }
                    int start = (int) (range >>> 32);
                    int end = (int) range;
                    int doneLocal = 0;
                    for (int p = start; p < end; p++) {
                        doneLocal += runActorChain(level, worldId, pool, entities, offset, resetNoAction,
                            inactiveTickFlags, preAlreadyRan, workerPreNeeded, soloPost, readyBuf[p],
                            partition, compIds, compFailed, succHead, succNext, succTarget,
                            pendingDeps, sideEffects, fxBits, anyPortal, anyFailure, failures,
                            workerPostRan, workerPreCanceled, parTracker, remaining, waveDone);
                    }
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        waveDone.complete(null);
                    }
                }
            } finally {
                if (wt != null) {
                    wt.chunkDemandActive = priorDemand;
                    wt.clearChunkCache();
                }
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
                if (enteredPermit) {
                    OwnerUnitPermit.exit();
                }
            }
        };

        int submitted = pool.submitFastFanout(workerCount, workerBody);
        if (submitted == 0) {
            for (int i = 0; i < count; i++) {
                Entity e = entities[i];
                if (!e.isRemoved()) {
                    if (inactiveTickFlags != null && inactiveTickFlags[i]) {
                        e.tickCount++;
                        if (((EntityBridge) e).bridge$forge$canUpdate()) {
                            ((io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange) e)
                                .bridge$inactiveTick();
                        }
                    } else {
                        if (!preAlreadyRan) {
                            if (resetNoAction != null && resetNoAction[i] && e instanceof Mob mob) {
                                mob.setNoActionTime(0);
                            }
                            e.setOldPosAndRot();
                            e.tickCount++;
                        }
                        if (workerPreNeeded
                                && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(e) || e.isRemoved())) {
                            workerPreCanceled[i] = true;
                            continue;
                        }
                        e.tick();
                    }
                }
            }
            copyBackSubSlice(offset, count, sideEffects, allSideEffects, allFxBits,
                failures, allFailures, workerPostRan, allWorkerPostRan,
                workerPreCanceled, allWorkerPreCanceled);
            return null;
        }

        boolean allowSteal = WorkerPool.hostStealParallelWorkEnabled();
        long stealYieldNanos = allowSteal && workerCount >= 2 && readyCount >= workerCount * 4 ? 20_000L : 0L;
        java.util.function.BooleanSupplier stealer = allowSteal ? () -> {
            int stolenSlot = claimVanillaTail(readyDeque, conflictRootCount);
            if (stolenSlot < 0) {
                return false;
            }
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("entity-region-batch-host:" + worldId);
            }
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            try {
                int doneLocal = runActorChain(level, worldId, pool, entities, offset,
                    resetNoAction, inactiveTickFlags, preAlreadyRan, workerPreNeeded,
                    soloPost, readyBuf[stolenSlot], partition, compIds, compFailed,
                    succHead, succNext, succTarget, pendingDeps, sideEffects, fxBits,
                    anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
                    parTracker, remaining, waveDone);
                if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                    waveDone.complete(null);
                }
            } finally {
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
                if (enteredPermit) {
                    OwnerUnitPermit.exit();
                }
            }
            return true;
        } : null;

        Runnable copyBack = offset == 0 ? null : () -> copyBackSubSlice(offset, count,
            sideEffects, allSideEffects, allFxBits, failures, allFailures,
            workerPostRan, allWorkerPostRan, workerPreCanceled, allWorkerPreCanceled);
        return new AsyncVanillaWaveHandle(waveDone, stealer, stealYieldNanos, copyBack);
    }

    private static void executeParallelWave(ServerLevel level, Entity[] allEntities,
                                            boolean[] allResetNoAction,
                                            boolean[] allInactiveTickFlags,
                                            int offset, int count, WorkerPool pool,
                                            boolean onHostThread, boolean preAlreadyRan,
                                            boolean workerPreNeeded,
                                            boolean soloPost,
                                            OwnerWorkerSideEffects[] allSideEffects,
                                            AtomicLongArray allFxBits, AtomicBoolean anyPortal,
                                            AtomicBoolean anyFailure, Throwable[] allFailures,
                                            boolean[] allWorkerPostRan,
                                            boolean[] allWorkerPreCanceled,
                                            Runnable hostOverlapPrep,
                                            ModTopologyWaveRuntime.ActiveWave overlappedModWave,
                                            RegionTickDagRuntime.PreLaunchedBeDag preBeDag,
                                            MacroRegionParTracker parTracker,
                                            boolean manageDeferral) {
        ModTopologyWaveRuntime.ActiveWave[] modRef = overlappedModWave != null
            ? new ModTopologyWaveRuntime.ActiveWave[]{overlappedModWave} : null;
        RegionTickDagRuntime.PreLaunchedBeDag[] beRef = preBeDag != null
            ? new RegionTickDagRuntime.PreLaunchedBeDag[]{preBeDag} : null;
        executeParallelWave(level, allEntities, allResetNoAction, allInactiveTickFlags,
            offset, count, pool, onHostThread, preAlreadyRan, workerPreNeeded, soloPost,
            allSideEffects, allFxBits, anyPortal, anyFailure, allFailures, allWorkerPostRan,
            allWorkerPreCanceled, hostOverlapPrep, null, modRef, beRef, parTracker, manageDeferral);
    }

    private static void executeParallelWave(ServerLevel level, Entity[] allEntities,
                                            boolean[] allResetNoAction,
                                            boolean[] allInactiveTickFlags,
                                            int offset, int count, WorkerPool pool,
                                            boolean onHostThread, boolean preAlreadyRan,
                                            boolean workerPreNeeded,
                                            boolean soloPost,
                                            OwnerWorkerSideEffects[] allSideEffects,
                                            AtomicLongArray allFxBits, AtomicBoolean anyPortal,
                                            AtomicBoolean anyFailure, Throwable[] allFailures,
                                            boolean[] allWorkerPostRan,
                                            boolean[] allWorkerPreCanceled,
                                            Runnable hostOverlapPrep,
                                            Runnable postSubmitLaunch,
                                            ModTopologyWaveRuntime.ActiveWave[] overlappedModWaveRef,
                                            RegionTickDagRuntime.PreLaunchedBeDag[] preBeDagRef,
                                            MacroRegionParTracker parTracker,
                                            boolean manageDeferral) {
        Entity[] entities = offset == 0 ? allEntities : Arrays.copyOfRange(allEntities, offset, offset + count);
        boolean[] resetNoAction = (offset == 0 || allResetNoAction == null)
            ? allResetNoAction : Arrays.copyOfRange(allResetNoAction, offset, offset + count);
        boolean[] inactiveTickFlags = (offset == 0 || allInactiveTickFlags == null)
            ? allInactiveTickFlags : Arrays.copyOfRange(allInactiveTickFlags, offset, offset + count);
        OwnerWorkerSideEffects[] sideEffects = offset == 0 ? allSideEffects : new OwnerWorkerSideEffects[count];
        AtomicLongArray fxBits = offset == 0 ? allFxBits : new AtomicLongArray((count + 63) >>> 6);
        Throwable[] failures = offset == 0 ? allFailures : new Throwable[count];
        boolean[] workerPostRan = offset == 0 ? allWorkerPostRan : new boolean[count];
        boolean[] workerPreCanceled = (offset == 0 || allWorkerPreCanceled == null)
            ? allWorkerPreCanceled : new boolean[count];

        NativeWritePartitioner.Partition partition =
            NativeWritePartitioner.partitionEntities(level, entities, count, pool);
        int[] inDegree = partition.inDegree();
        int[] succHead = partition.succHead();
        int[] succNext = partition.succNext();
        int[] succTarget = partition.succTarget();
        int[] compIds = partition.componentIds();

        AtomicInteger[] pendingDeps = new AtomicInteger[count];
        int[] readyBuf = new int[count];
        int readyCount = 0;
        for (int i = 0; i < count; i++) {
            int deg = inDegree[i];
            if (deg == 0) {
                readyBuf[readyCount++] = i;
            } else {
                pendingDeps[i] = new AtomicInteger(deg);
            }
        }
        int insert = 0;
        if (partition.conflictComponentCount() > 0 && readyCount > 1) {
            for (int r = 0; r < readyCount; r++) {
                int idx = readyBuf[r];
                if (partition.componentSize(idx) > 1) {
                    if (r != insert) {
                        readyBuf[r] = readyBuf[insert];
                        readyBuf[insert] = idx;
                    }
                    insert++;
                }
            }
            if (insert > 1) {
                sortConflictRootsLargestFirst(readyBuf, insert, partition);
            }
        }
        int indepCount = readyCount - insert;
        if (indepCount >= 64) {
            final int buckets = 1024;
            int[] counts = new int[buckets];
            int[] offsets = new int[buckets];
            int[] scratch = new int[indepCount];
            for (int r = insert; r < readyCount; r++) {
                Entity e = entities[readyBuf[r]];
                int b = (((e.getBlockX() >> 5) * 31) ^ (e.getBlockZ() >> 5)) & (buckets - 1);
                counts[b]++;
            }
            int acc = 0;
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c >= 8) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c >= 3 && c < 8) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int b = 0; b < buckets; b++) {
                int c = counts[b];
                if (c > 0 && c < 3) {
                    offsets[b] = acc;
                    acc += c;
                }
            }
            for (int r = insert; r < readyCount; r++) {
                int idx = readyBuf[r];
                Entity e = entities[idx];
                int b = (((e.getBlockX() >> 5) * 31) ^ (e.getBlockZ() >> 5)) & (buckets - 1);
                scratch[offsets[b]++] = idx;
            }
            System.arraycopy(scratch, 0, readyBuf, insert, indepCount);
        }

        AtomicBoolean[] compFailed = partition.conflictComponentCount() > 0
            ? new AtomicBoolean[count] : null;
        if (compFailed != null) {
            for (int i = 0; i < count; i++) {
                int cid = compIds[i];
                if (compFailed[cid] == null) {
                    compFailed[cid] = new AtomicBoolean();
                }
            }
        }

        AtomicLong readyDeque = new AtomicLong(readyCount & 0xFFFFFFFFL);
        AtomicInteger remaining = new AtomicInteger(count);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int workerCount = Math.min(pool.count(), Math.max(1, readyCount));
        int submitCount = onHostThread ? workerCount : Math.max(0, workerCount - 1);
        int bulkClaim = Math.min(24, Math.max(4, readyCount / Math.max(1, workerCount * 4)));
        int midThreshold = (readyCount * 3) / 4;
        int fineThreshold = (readyCount * 92) / 100;
        String worldId = level.dimension().location().toString();
        final int conflictRootCount = insert;

        Runnable workerBody = () -> {
            WorkerPool.PrtsWorkerThread wt =
                Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
            boolean priorDemand = wt != null && wt.chunkDemandActive;
            boolean enteredPermit = !OwnerUnitPermit.authorized();
            boolean enteredBody = !OwnerBodyMarker.active();
            if (enteredPermit) {
                OwnerUnitPermit.enter(worldId);
                OwnerUnitPermit.bindLease("entity-region-batch:" + worldId);
            }
            if (enteredBody) {
                OwnerBodyMarker.enter();
            }
            if (wt != null) {
                wt.chunkDemandActive = true;
            }
            try {
                while (true) {
                    long range = claimVanillaHead(readyDeque, conflictRootCount, midThreshold,
                        fineThreshold, bulkClaim);
                    if (range < 0L) {
                        break;
                    }
                    int start = (int) (range >>> 32);
                    int end = (int) range;
                    int doneLocal = 0;
                    for (int p = start; p < end; p++) {
                        doneLocal += runActorChain(level, worldId, pool, entities, offset, resetNoAction,
                            inactiveTickFlags, preAlreadyRan, workerPreNeeded, soloPost, readyBuf[p],
                            partition, compIds, compFailed, succHead, succNext, succTarget,
                            pendingDeps, sideEffects, fxBits, anyPortal, anyFailure, failures,
                            workerPostRan, workerPreCanceled, parTracker, remaining, waveDone);
                    }
                    if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                        waveDone.complete(null);
                    }
                }
            } finally {
                if (wt != null) {
                    wt.chunkDemandActive = priorDemand;
                    wt.clearChunkCache();
                }
                if (enteredBody) {
                    OwnerBodyMarker.exit();
                }
                if (enteredPermit) {
                    OwnerUnitPermit.exit();
                }
            }
        };

        if (manageDeferral) {
            OwnerReadDemand.enterWaveDeferral();
        }
        try {
            int submitted = pool.submitFastFanout(submitCount, workerBody);
            if (postSubmitLaunch != null) {
                postSubmitLaunch.run();
            }
            if (!onHostThread) {
                workerBody.run();
            } else if (submitted == 0) {
                for (int i = 0; i < count; i++) {
                    Entity e = entities[i];
                    if (!e.isRemoved()) {
                        if (inactiveTickFlags != null && inactiveTickFlags[i]) {
                            e.tickCount++;
                            if (((EntityBridge) e).bridge$forge$canUpdate()) {
                                ((io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange) e)
                                    .bridge$inactiveTick();
                            }
                        } else {
                            if (!preAlreadyRan) {
                                if (resetNoAction != null && resetNoAction[i] && e instanceof Mob mob) {
                                    mob.setNoActionTime(0);
                                }
                                e.setOldPosAndRot();
                                e.tickCount++;
                            }
                            if (workerPreNeeded
                                    && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(e) || e.isRemoved())) {
                                workerPreCanceled[i] = true;
                                continue;
                            }
                            e.tick();
                        }
                    }
                }
                copyBackSubSlice(offset, count, sideEffects, allSideEffects, allFxBits,
                    failures, allFailures, workerPostRan, allWorkerPostRan,
                    workerPreCanceled, allWorkerPreCanceled);
                return;
            }

            if (onHostThread && hostOverlapPrep != null) {
                hostOverlapPrep.run();
            }

            boolean allowSteal = onHostThread && WorkerPool.hostStealParallelWorkEnabled();
            long stealYieldNanos = allowSteal && workerCount >= 2 && readyCount >= workerCount * 4 ? 20_000L : 0L;
            long stealCooldownNanos = 0L;
            java.util.function.BooleanSupplier hostStealer = allowSteal ? () -> {
                int stolenSlot = claimVanillaTail(readyDeque, conflictRootCount);
                if (stolenSlot >= 0) {
                    boolean enteredPermit = !OwnerUnitPermit.authorized();
                    boolean enteredBody = !OwnerBodyMarker.active();
                    if (enteredPermit) {
                        OwnerUnitPermit.enter(worldId);
                        OwnerUnitPermit.bindLease("entity-region-batch-host:" + worldId);
                    }
                    if (enteredBody) {
                        OwnerBodyMarker.enter();
                    }
                    try {
                        int doneLocal = runActorChain(level, worldId, pool, entities, offset,
                            resetNoAction, inactiveTickFlags, preAlreadyRan, workerPreNeeded,
                            soloPost, readyBuf[stolenSlot], partition, compIds, compFailed,
                            succHead, succNext, succTarget, pendingDeps, sideEffects, fxBits,
                            anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
                            parTracker, remaining, waveDone);
                        if (doneLocal > 0 && remaining.addAndGet(-doneLocal) == 0) {
                            waveDone.complete(null);
                        }
                    } finally {
                        if (enteredBody) {
                            OwnerBodyMarker.exit();
                        }
                        if (enteredPermit) {
                            OwnerUnitPermit.exit();
                        }
                    }
                    return true;
                }
                ModTopologyWaveRuntime.ActiveWave overlappedModWave =
                    overlappedModWaveRef != null ? overlappedModWaveRef[0] : null;
                if (overlappedModWave != null && overlappedModWave.tryStealTailOnHost()) {
                    return true;
                }
                RegionTickDagRuntime.PreLaunchedBeDag preBeDag =
                    preBeDagRef != null ? preBeDagRef[0] : null;
                return preBeDag != null && preBeDag.tryStealTailOnHost();
            } : null;
            io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                waveDone, true, false, hostStealer, stealYieldNanos, stealCooldownNanos);
            copyBackSubSlice(offset, count, sideEffects, allSideEffects, allFxBits,
                failures, allFailures, workerPostRan, allWorkerPostRan,
                workerPreCanceled, allWorkerPreCanceled);
        } finally {
            if (manageDeferral) {
                OwnerReadDemand.exitWaveDeferral();
            }
        }
    }

    private static void copyBackSubSlice(int offset, int count,
                                         OwnerWorkerSideEffects[] sideEffects,
                                         OwnerWorkerSideEffects[] allSideEffects,
                                         AtomicLongArray allFxBits,
                                         Throwable[] failures, Throwable[] allFailures,
                                         boolean[] workerPostRan, boolean[] allWorkerPostRan,
                                         boolean[] workerPreCanceled, boolean[] allWorkerPreCanceled) {
        if (offset == 0) {
            return;
        }
        for (int i = 0; i < count; i++) {
            int dst = offset + i;
            OwnerWorkerSideEffects fx = sideEffects[i];
            if (fx != null) {
                allSideEffects[dst] = fx;
                int word = dst >>> 6;
                long mask = 1L << (dst & 63);
                long prev;
                do {
                    prev = allFxBits.get(word);
                } while (!allFxBits.compareAndSet(word, prev, prev | mask));
            }
            allFailures[dst] = failures[i];
            allWorkerPostRan[dst] = workerPostRan[i];
            if (workerPreCanceled != null && allWorkerPreCanceled != null) {
                allWorkerPreCanceled[dst] = workerPreCanceled[i];
            }
        }
    }

    private static int runActorChain(ServerLevel level, String worldId, WorkerPool pool,
                                     Entity[] entities, int sliceOffset, boolean[] resetNoAction,
                                     boolean[] inactiveTickFlags,
                                     boolean preAlreadyRan, boolean workerPreNeeded,
                                     boolean soloPost, int seatIdx,
                                     NativeWritePartitioner.Partition partition, int[] compIds,
                                     AtomicBoolean[] compFailed, int[] succHead, int[] succNext,
                                     int[] succTarget, AtomicInteger[] pendingDeps,
                                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                                     AtomicBoolean anyPortal, AtomicBoolean anyFailure,
                                     Throwable[] failures, boolean[] workerPostRan,
                                     boolean[] workerPreCanceled,
                                     MacroRegionParTracker parTracker,
                                     AtomicInteger remaining,
                                     CompletableFuture<Void> waveDone) {
        int cur = seatIdx;
        int completed = 0;
        while (cur >= 0) {
            Entity entity = entities[cur];
            AtomicBoolean cf = compFailed == null ? null : compFailed[compIds[cur]];
            if ((cf == null || !cf.get()) && !entity.isRemoved()) {
                OwnerRandomContext.enter(level, entity, "entity");
                OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(
                    entity, partition.memberIdsFor(cur));
                try {
                    if (inactiveTickFlags != null && inactiveTickFlags[cur]) {
                        entity.tickCount++;
                        if (((EntityBridge) entity).bridge$forge$canUpdate()) {
                            ((io.izzel.arclight.common.bridge.optimization.EntityBridge_ActivationRange) entity)
                                .bridge$inactiveTick();
                        }
                    } else {
                        if (!preAlreadyRan) {
                            if (resetNoAction != null && resetNoAction[cur] && entity instanceof Mob mob) {
                                mob.setNoActionTime(0);
                            }
                            entity.setOldPosAndRot();
                            entity.tickCount++;
                        }
                        if (workerPreNeeded
                                && (!ServerThreadOwnerPhase.dispatchWorkerPreAllowed(entity) || entity.isRemoved())) {
                            workerPreCanceled[cur] = true;
                        } else {
                            entity.tick();
                            if (!soloPost && !entity.isRemoved()
                                    && ServerThreadOwnerPhase.dispatchWorkerPost(entity)) {
                                workerPostRan[cur] = true;
                            }
                        }
                    }
                } catch (OwnerReadDemand.ColdChunkPendingSignal ignored) {
                    // Cold chunk read deferred without blocking host; skip this tick step cleanly.
                } catch (Throwable thrown) {
                    if (OwnerReadDemand.unwrapColdChunkPending(thrown) == null) {
                        failures[cur] = thrown;
                        anyFailure.set(true);
                        if (cf != null) {
                            cf.set(true);
                        }
                    }
                } finally {
                    OwnerWorkerSideEffects fx = OwnerWorkerSideEffects.unbind(priorFx);
                    if (fx != null) {
                        sideEffects[cur] = fx;
                        int word = cur >>> 6;
                        long mask = 1L << (cur & 63);
                        long prevBits;
                        do {
                            prevBits = fxBits.get(word);
                        } while ((prevBits & mask) == 0L
                            && !fxBits.compareAndSet(word, prevBits, prevBits | mask));
                    }
                    if (entity.portalProcess != null) {
                        anyPortal.set(true);
                    }
                    io.izzel.arclight.common.mod.util.ArclightCaptures.resetCurrentWorkerFrame();
                    OwnerRandomContext.exit();
                }
            }
            completed++;
            if (parTracker != null) {
                parTracker.onEntityComplete(sliceOffset + cur);
            }
            int nextLocal = -1;
            for (int e = succHead[cur]; e != -1; e = succNext[e]) {
                int succ = succTarget[e];
                if (pendingDeps[succ].decrementAndGet() == 0) {
                    if (nextLocal < 0) {
                        nextLocal = succ;
                    } else {
                        final int forked = succ;
                        boolean forkedOk = pool.submitFast(() -> {
                            WorkerPool.PrtsWorkerThread wt =
                                Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                            boolean priorDemand = wt != null && wt.chunkDemandActive;
                            boolean enteredPermit = !OwnerUnitPermit.authorized();
                            boolean enteredBody = !OwnerBodyMarker.active();
                            if (enteredPermit) {
                                OwnerUnitPermit.enter(worldId);
                                OwnerUnitPermit.bindLease("entity-region-batch:" + worldId);
                            }
                            if (enteredBody) {
                                OwnerBodyMarker.enter();
                            }
                            if (wt != null) {
                                wt.chunkDemandActive = true;
                            }
                            try {
                                int done = runActorChain(level, worldId, pool, entities, sliceOffset,
                                    resetNoAction, inactiveTickFlags, preAlreadyRan, workerPreNeeded,
                                    soloPost, forked, partition, compIds, compFailed, succHead,
                                    succNext, succTarget, pendingDeps, sideEffects, fxBits,
                                    anyPortal, anyFailure, failures, workerPostRan, workerPreCanceled,
                                    parTracker, remaining, waveDone);
                                if (done > 0 && remaining.addAndGet(-done) == 0) {
                                    waveDone.complete(null);
                                }
                            } finally {
                                if (wt != null) {
                                    wt.chunkDemandActive = priorDemand;
                                    wt.clearChunkCache();
                                }
                                if (enteredBody) {
                                    OwnerBodyMarker.exit();
                                }
                                if (enteredPermit) {
                                    OwnerUnitPermit.exit();
                                }
                            }
                        });
                        if (!forkedOk) {
                            completed += runActorChain(level, worldId, pool, entities, sliceOffset,
                                resetNoAction, inactiveTickFlags, preAlreadyRan, workerPreNeeded,
                                soloPost, forked, partition, compIds, compFailed, succHead, succNext,
                                succTarget, pendingDeps, sideEffects, fxBits, anyPortal, anyFailure,
                                failures, workerPostRan, workerPreCanceled, parTracker, remaining, waveDone);
                        }
                    }
                }
            }
            cur = nextLocal;
        }
        return completed;
    }

    static final String CREATE_SUPER_GLUE_CIRCUIT_KEY =
        "cls:com.simibubi.create.content.contraptions.glue.SuperGlueEntity";

    static long[] buildModEntitySeedChunks(Entity entity, BlockPos pos, int radius) {
        return buildModEntitySeedChunks(entity, pos, radius, false);
    }

    static long[] buildModEntitySeedChunks(Entity entity, BlockPos pos, int radius,
                                           boolean singleCenterChunk) {
        if (radius == 0 && singleCenterChunk) {
            return new long[]{ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)};
        }
        if (entity != null) {
            net.minecraft.world.phys.AABB bb = entity.getBoundingBox();
            if (bb != null) {
                int minCx = net.minecraft.util.Mth.floor(bb.minX) >> 4;
                int maxCx = net.minecraft.util.Mth.floor(bb.maxX) >> 4;
                int minCz = net.minecraft.util.Mth.floor(bb.minZ) >> 4;
                int maxCz = net.minecraft.util.Mth.floor(bb.maxZ) >> 4;
                int spanX = maxCx - minCx + 1;
                int spanZ = maxCz - minCz + 1;
                if ((spanX > 1 || spanZ > 1) && spanX <= 16 && spanZ <= 16) {
                    long[] out = new long[spanX * spanZ];
                    int k = 0;
                    for (int cx = minCx; cx <= maxCx; cx++) {
                        for (int cz = minCz; cz <= maxCz; cz++) {
                            out[k++] = ChunkPos.asLong(cx, cz);
                        }
                    }
                    return out;
                }
            }
        }
        return buildModEntitySeedChunks(pos, radius);
    }

    private static long[] buildModEntitySeedChunks(BlockPos pos, int radius) {
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        long own = ChunkPos.asLong(cx, cz);
        if (radius > 0) {
            return new long[]{own};
        }
        int lx = pos.getX() & 15;
        int lz = pos.getZ() & 15;
        int dx = lx <= 1 ? -1 : (lx >= 14 ? 1 : 0);
        int dz = lz <= 1 ? -1 : (lz >= 14 ? 1 : 0);
        if (dx == 0 && dz == 0) {
            return new long[]{own};
        }
        if (dx != 0 && dz != 0) {
            return new long[]{
                own,
                ChunkPos.asLong(cx + dx, cz),
                ChunkPos.asLong(cx, cz + dz),
                ChunkPos.asLong(cx + dx, cz + dz)
            };
        }
        return new long[]{own, ChunkPos.asLong(cx + dx, cz + dz)};
    }

    private static void sortConflictRootsLargestFirst(int[] buf, int count,
                                                      NativeWritePartitioner.Partition partition) {
        if (count <= 32) {
            for (int i = 1; i < count; i++) {
                int key = buf[i];
                int keySize = partition.componentSize(key);
                int j = i - 1;
                while (j >= 0 && partition.componentSize(buf[j]) < keySize) {
                    buf[j + 1] = buf[j];
                    j--;
                }
                buf[j + 1] = key;
            }
            return;
        }
        long[] packed = new long[count];
        for (int i = 0; i < count; i++) {
            int idx = buf[i];
            int size = partition.componentSize(idx);
            packed[i] = (((long) (Integer.MAX_VALUE - size)) << 32) | (idx & 0xFFFFFFFFL);
        }
        java.util.Arrays.sort(packed);
        for (int i = 0; i < count; i++) {
            buf[i] = (int) packed[i];
        }
    }

    public static long batchWaves() {
        return BATCH_WAVES.get();
    }

    public static long batchEntitiesParallel() {
        return BATCH_ENTITIES_PARALLEL.get();
    }

    public static long batchEntitiesSerial() {
        return BATCH_ENTITIES_SERIAL.get();
    }
}
