/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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

    private static final int MIN_BATCH_ENTITIES = 64;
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
        final boolean soloPre;
        final boolean soloPost;
        final io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
            preparedPlayerWave;

        PreparedWave(ServerLevel level, int serverTick, boolean activationCheck,
                     Predicate<Entity> shouldDiscard, Entity[] parallelArr,
                     boolean[] inactiveTickFlags, int parallelCount, int activeParallelCount,
                     int inactiveParallelCount,
                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                     AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] failures,
                     boolean[] workerPostRan,
                     Entity[] serialArr, int serialCount,
                     ModTopologyRuleRegistry.Resolution[] preResolvedSerial,
                     boolean soloPre, boolean soloPost,
                     io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
                         preparedPlayerWave) {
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
            this.serialArr = serialArr;
            this.serialCount = serialCount;
            this.preResolvedSerial = preResolvedSerial;
            this.soloPre = soloPre;
            this.soloPost = soloPost;
            this.preparedPlayerWave = preparedPlayerWave;
        }
    }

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

    /** Drops any pending prepared wave for an unloaded dimension. */
    public static void evictWorld(ServerLevel level) {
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
        PreparedWave wave = buildAndRunParallel(level, tickList, shouldDiscard, serverTick, false);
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
            level.getServer().getTickCount(), true);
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
                                                    int serverTick, boolean onHostThread) {
        if (!(tickList instanceof ServerThreadOwnerPhase.EntityTickListSnapshot snap)) {
            return null;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return null;
        }
        Entity[] snapshot = snap.prts$snapshotArray();
        int total = snapshot.length;
        if (total < MIN_BATCH_ENTITIES) {
            return null;
        }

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

        Entity[] parallelArr = new Entity[parallelTotal];
        boolean[] resetNoAction = fastParallelDespawn ? new boolean[parallelTotal] : null;
        boolean[] inactiveTickFlags = null;
        Entity[] serialArr = new Entity[serialTotal];
        int pOut = 0;
        int activeParallelOut = 0;
        int sOut = 0;
        for (int i = 0; i < total; i++) {
            byte d = decision[i];
            if (d == 1 || d == 3) {
                Entity e = snapshot[i];
                if (!fastParallelDespawn) {
                    e.checkDespawn();
                    if (e.isRemoved()) {
                        continue;
                    }
                } else if (d == 3 && !soloPre && e instanceof Mob mob) {
                    mob.setNoActionTime(0);
                }
                if (!soloPre) {
                    e.setOldPosAndRot();
                    e.tickCount++;
                    if (!ServerThreadOwnerPhase.dispatchRegionBatchPreAllowed(e) || e.isRemoved()) {
                        continue;
                    }
                    if (e.isPassenger() || e.isVehicle()) {
                        e.tick();
                        if (!soloPost && !e.isRemoved()) {
                            ServerThreadOwnerPhase.dispatchRegionBatchPost(e);
                        }
                        continue;
                    }
                } else if (d == 3) {
                    resetNoAction[pOut] = true;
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
        ModTopologyRuleRegistry.Resolution[] preResolvedSerial = null;
        if (pOut > 0) {
            sideEffects = new OwnerWorkerSideEffects[pOut];
            fxBits = new AtomicLongArray((pOut + 63) >>> 6);
            anyPortal = new AtomicBoolean();
            anyFailure = new AtomicBoolean();
            failures = new Throwable[pOut];
            workerPostRan = new boolean[pOut];
            Runnable hostOverlapPrep = null;
            if (onHostThread && sOut >= 2 && KernelSettings.modParallelFast()) {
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
            executeParallelWave(level, parallelArr, resetNoAction, inactiveTickFlags, pOut, pool,
                onHostThread, !soloPre, soloPost, sideEffects, fxBits, anyPortal, anyFailure,
                failures, workerPostRan, hostOverlapPrep);
        }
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
            if (parallelPlayers != null && parallelPlayers.size() >= 2) {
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
            sideEffects, fxBits, anyPortal, anyFailure, failures, workerPostRan, serialArr, sOut,
            preResolvedSerial, soloPre, soloPost, preparedPlayerWave);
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

    private static void flushWaveOnServerThread(PreparedWave wave, Consumer<Entity> vanillaTickAction) {
        int pOut = wave.parallelCount;
        int totalParallel = pOut + wave.inactiveParallelCount;
        if (totalParallel > 0) {
            if (wave.soloPre) {
                ServerThreadOwnerPhase.recordRegionBatchPreCount(totalParallel);
            }
            BATCH_WAVES.incrementAndGet();
            BATCH_ENTITIES_PARALLEL.addAndGet(totalParallel);
        }
        if (pOut > 0) {
            AtomicLongArray fxBits = wave.fxBits;
            for (int w = 0, wn = fxBits.length(); w < wn; w++) {
                long bits = fxBits.get(w);
                while (bits != 0L) {
                    int bit = Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    int idx = (w << 6) | bit;
                    OwnerWorkerSideEffects fx = wave.sideEffects[idx];
                    if (fx != null) {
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
                int skippedHost = 0;
                for (int i = 0; i < pOut; i++) {
                    if (wave.failures[i] == null && (inactiveFlags == null || !inactiveFlags[i])) {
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
            if (wave.anyFailure.get()) {
                for (int i = 0; i < pOut; i++) {
                    if (wave.failures[i] != null) {
                        Entity e = wave.parallelArr[i];
                        CrashReport report = CrashReport.forThrowable(wave.failures[i], "Ticking entity");
                        CrashReportCategory category = report.addCategory("Entity being ticked");
                        e.fillCrashReportCategory(category);
                        throw new ReportedException(report);
                    }
                }
            }
        }
        int sOut = wave.serialCount;
        if (wave.preparedPlayerWave != null) {
            BATCH_ENTITIES_SERIAL.addAndGet(wave.preparedPlayerWave.players().size());
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .finishPreparedPlayerEntityTicks(wave.preparedPlayerWave, vanillaTickAction::accept);
            runModAndHostSerialEntities(wave, wave.serialArr, sOut, vanillaTickAction);
        } else if (sOut > 0) {
            List<net.minecraft.server.level.ServerPlayer> parallelPlayers = null;
            List<Entity> serialOthers = null;
            if (sOut >= 8
                && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasNeoForgePlayerTickPreListeners()
                && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasNeoForgePlayerTickPostListeners()) {
                boolean foodListeners = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .hasFoodOrRegainListeners();
                for (int i = 0; i < sOut; i++) {
                    Entity e = wave.serialArr[i];
                    if (e.isRemoved()) {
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
            if (parallelPlayers != null && parallelPlayers.size() >= 2) {
                BATCH_ENTITIES_SERIAL.addAndGet(parallelPlayers.size());
                io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .runParallelPlayerEntityTicks(parallelPlayers, vanillaTickAction::accept);
                if (serialOthers != null && !serialOthers.isEmpty()) {
                    Entity[] rem = serialOthers.toArray(new Entity[0]);
                    runModAndHostSerialEntities(wave, rem, rem.length, vanillaTickAction);
                }
            } else {
                runModAndHostSerialEntities(wave, wave.serialArr, sOut, vanillaTickAction);
            }
        }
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
        List<Entity> modEntities = null;
        List<ModTopologyRuleRegistry.Resolution> modResolutions = null;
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
            e.setOldPosAndRot();
            e.tickCount++;
            if (!wave.soloPre) {
                if (!ServerThreadOwnerPhase.dispatchRegionBatchPreAllowed(e) || e.isRemoved()) {
                    continue;
                }
            }
            if (modEntities == null) {
                modEntities = new ArrayList<>(Math.min(count, 64));
                modResolutions = new ArrayList<>(Math.min(count, 64));
            }
            modEntities.add(e);
            modResolutions.add(res);
        }

        if (modEntities != null && !modEntities.isEmpty()) {
            int mCount = modEntities.size();
            OwnerWorkerSideEffects[] modSideEffects = new OwnerWorkerSideEffects[mCount];
            boolean[] modWorkerPostRan = new boolean[mCount];
            AtomicBoolean modAnyFx = new AtomicBoolean();
            AtomicBoolean modAnyPortal = new AtomicBoolean();
            List<ModTopologyWaveRuntime.WorkUnit> units = new ArrayList<>(mCount);
            for (int i = 0; i < mCount; i++) {
                final int unitIdx = i;
                final Entity entity = modEntities.get(i);
                ModTopologyRuleRegistry.Resolution res = modResolutions.get(i);
                BlockPos pos = entity.blockPosition();
                int radius = res.footprintRadius();
                long[] seed = buildModEntitySeedChunks(pos, radius);
                String circuitKey = res.circuitKey();
                units.add(new ModTopologyWaveRuntime.WorkUnit(
                    worldId, circuitKey, ModDomain.Kind.ENTITY, res.tier(),
                    res.topologyKey(), res.processMutexKey(), seed, radius,
                    () -> {
                        if (entity.isRemoved()) {
                            return;
                        }
                        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
                            boolean enteredBody = !OwnerBodyMarker.active();
                            if (enteredBody) {
                                OwnerBodyMarker.enter();
                            }
                            OwnerRandomContext.enter(level, entity, "mod-entity");
                            OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(entity, null);
                            try {
                                tickModEntityBody(entity);
                                if (!wave.soloPost && !entity.isRemoved()
                                        && ServerThreadOwnerPhase.dispatchWorkerPost(entity)) {
                                    modWorkerPostRan[unitIdx] = true;
                                }
                            } catch (Throwable thrown) {
                                if (!(thrown instanceof ModWaveScope.CrossIslandWriteException)) {
                                    EntityAdmissionPolicy.quarantineOnWorkerFailure(entity, thrown);
                                }
                                throw thrown;
                            } finally {
                                OwnerWorkerSideEffects fx = OwnerWorkerSideEffects.unbind(priorFx);
                                if (fx != null) {
                                    modSideEffects[unitIdx] = fx;
                                    modAnyFx.set(true);
                                }
                                if (entity.portalProcess != null) {
                                    modAnyPortal.set(true);
                                }
                                OwnerRandomContext.exit();
                                if (enteredBody) {
                                    OwnerBodyMarker.exit();
                                }
                            }
                        } else {
                            tickModEntityBody(entity);
                            if (entity.portalProcess != null) {
                                modAnyPortal.set(true);
                            }
                        }
                    }));
            }
            if (wave.soloPre) {
                ServerThreadOwnerPhase.recordRegionBatchPreCount(mCount);
            }
            ModTopologyWaveRuntime.PreparedWave preparedModWave =
                ModTopologyWaveRuntime.prepareWave(worldId, units);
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
                    if (!preparedModWave.ownsChunkWithinRadius(ck, 2)) {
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
            if (preparedModWave != null) {
                ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.ENTITY, preparedModWave, hostOverlapWork);
            } else if (hostOverlapWork != null) {
                hostOverlapWork.run();
            }
            hostSerial = postWaveHostSerial;
            BATCH_ENTITIES_PARALLEL.addAndGet(mCount);
            if (modAnyFx.get()) {
                for (int i = 0; i < mCount; i++) {
                    OwnerWorkerSideEffects fx = modSideEffects[i];
                    if (fx != null) {
                        fx.flushOnServerThread();
                    }
                }
            }
            if (wave.soloPost) {
                ServerThreadOwnerPhase.recordRegionBatchPostCount(mCount);
            } else {
                boolean hostPostNeeded = ServerThreadOwnerPhase.hasHostPostListeners();
                int skippedHost = 0;
                for (int i = 0; i < mCount; i++) {
                    Entity entity = modEntities.get(i);
                    if (!entity.isRemoved()) {
                        if (modWorkerPostRan[i]) {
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
            if (modAnyPortal.get()) {
                for (int i = 0; i < mCount; i++) {
                    Entity entity = modEntities.get(i);
                    if (entity.portalProcess != null && !entity.isRemoved()) {
                        ((EntityBridge) entity).bridge$postTick();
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

    private static ModTopologyRuleRegistry.Resolution tryResolveModParallelEntity(
            Predicate<Entity> shouldDiscard, String worldId, Entity entity) {
        if (entity instanceof Player || !entity.isAlive() || entity.isPassenger()
                || entity.portalProcess != null || shouldDiscard.test(entity)) {
            return null;
        }
        Class<?> type = entity.getClass();
        if (type.getName().startsWith("net.minecraft.")) {
            return tryResolveVanillaForeignAiEntity(worldId, entity, type);
        }
        if (EntityAdmissionPolicy.isQuarantined(type)
                || EntityAdmissionPolicy.classifyClass(type) == EntityAdmissionPolicy.Tier.COMPAT_BOSS) {
            return null;
        }
        if (entity.isVehicle() && hasPlayerPassenger(entity)) {
            return null;
        }
        ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
            entity, worldId, entity.blockPosition(), Long.MIN_VALUE, ModDomain.Kind.ENTITY);
        return res.tier().allowsParallelWave() ? res : null;
    }

    /** Routes admitted vanilla entity classes carrying third-party AI goals through the spatial
     * topology wave with per-class circuit-breaker demotion instead of dropping them to host serial. */
    private static ModTopologyRuleRegistry.Resolution tryResolveVanillaForeignAiEntity(
            String worldId, Entity entity, Class<?> type) {
        if (entity.isVehicle() || EntityAdmissionPolicy.isQuarantined(type)
                || EntityAdmissionPolicy.classifyClass(type).isCompat()) {
            return null;
        }
        if (entity instanceof LivingEntity living && (living.hurtTime != 0 || living.isSleeping())) {
            return null;
        }
        if (entity instanceof Mob mob) {
            if (mob.isNoAi()) {
                return null;
            }
            if (mob instanceof Villager v && (v.getPose() == Pose.SLEEPING
                    || v.getBrain().isActive(Activity.REST)
                    || v.getBrain().isActive(Activity.PANIC))) {
                return null;
            }
        }
        String classKey = "cls:" + type.getName();
        ModDomain.Tier effective = io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker
            .effectiveTier(classKey, ModDomain.Kind.ENTITY, ModDomain.Tier.L1_5_TOPOLOGY);
        if (!effective.allowsParallelWave()) {
            return null;
        }
        if (effective == ModDomain.Tier.L1_LANE) {
            String laneKey = "lane:vanilla-mod-ai:" + type.getSimpleName();
            return new ModTopologyRuleRegistry.Resolution(ModDomain.Tier.L1_LANE, "minecraft",
                "vanilla-mod-ai", classKey, laneKey, laneKey, 1, false);
        }
        BlockPos pos = entity.blockPosition();
        long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        String topoKey = "vanilla-mod-ai:" + worldId + ":chunk:" + ck;
        return new ModTopologyRuleRegistry.Resolution(effective, "minecraft",
            "vanilla-mod-ai", classKey, topoKey, "", 1, false);
    }

    private static boolean hasPlayerPassenger(Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p instanceof Player || (p.isVehicle() && hasPlayerPassenger(p))) {
                return true;
            }
        }
        return false;
    }

    private static void tickModEntityBody(Entity entity) {
        entity.tick();
        if (!entity.isRemoved() && entity.isVehicle()) {
            tickModPassengers(entity);
        }
    }

    private static void tickModPassengers(Entity vehicle) {
        List<Entity> passengers = vehicle.getPassengers();
        for (int i = 0, n = passengers.size(); i < n; i++) {
            Entity p = passengers.get(i);
            if (p.isRemoved() || p.getVehicle() != vehicle) {
                continue;
            }
            p.setOldPosAndRot();
            p.tickCount++;
            p.rideTick();
            if (!p.isRemoved() && p.isVehicle()) {
                tickModPassengers(p);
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

    private static void executeParallelWave(ServerLevel level, Entity[] entities,
                                            boolean[] resetNoAction, boolean[] inactiveTickFlags,
                                            int count, WorkerPool pool,
                                            boolean onHostThread, boolean preAlreadyRan,
                                            boolean soloPost,
                                            OwnerWorkerSideEffects[] sideEffects,
                                            AtomicLongArray fxBits, AtomicBoolean anyPortal,
                                            AtomicBoolean anyFailure, Throwable[] failures,
                                            boolean[] workerPostRan,
                                            Runnable hostOverlapPrep) {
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
        boolean hasDeps = false;
        for (int i = 0; i < count; i++) {
            int deg = inDegree[i];
            if (deg == 0) {
                readyBuf[readyCount++] = i;
            } else {
                pendingDeps[i] = new AtomicInteger(deg);
                hasDeps = true;
            }
        }
        // LPT priority: place multi-actor conflict component roots ahead of singletons and sort
        // them largest-first so the longest actor chains launch immediately on separate workers.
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
        // Cluster independent entities by 2x2-chunk spatial buckets with 3-tier LPT priority
        // (dense >=8 buckets first, medium 3..7 second, sparse 1..2 last) so hot chunks launch
        // immediately while sparse singletons fill the wave tail cleanly.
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

        AtomicInteger readyCursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(count);
        CompletableFuture<Void> waveDone = new CompletableFuture<>();
        int workerCount = Math.min(pool.count(), Math.max(1, readyCount));
        int submitCount = onHostThread ? workerCount : Math.max(0, workerCount - 1);
        int bulkClaim = Math.min(24, Math.max(4, readyCount / Math.max(1, workerCount * 4)));
        int midThreshold = (readyCount * 3) / 4;
        int fineThreshold = (readyCount * 92) / 100;
        String worldId = level.dimension().location().toString();
        final int finalReadyCount = readyCount;
        final int conflictRootCount = insert;

        // Zero-parking work-stealing: conflict chains are claimed 1-by-1 largest-first so heavy
        // spatial chains never stack onto one worker via bulk claims, followed by 3-tier dynamic
        // bulk -> 4 -> 1 claims for independent entities.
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
                    int curPos = readyCursor.get();
                    int step;
                    if (curPos < conflictRootCount) {
                        step = 1;
                    } else if (curPos < midThreshold) {
                        step = bulkClaim;
                    } else if (curPos < fineThreshold) {
                        step = 4;
                    } else {
                        step = 1;
                    }
                    int start = readyCursor.getAndAdd(step);
                    if (start >= finalReadyCount) {
                        break;
                    }
                    int end = Math.min(finalReadyCount, start + step);
                    int doneLocal = 0;
                    for (int p = start; p < end; p++) {
                        doneLocal += runActorChain(level, worldId, pool, entities, resetNoAction,
                            inactiveTickFlags, preAlreadyRan, soloPost, readyBuf[p], partition, compIds,
                            compFailed, succHead, succNext, succTarget, pendingDeps, sideEffects,
                            fxBits, anyPortal, anyFailure, failures, workerPostRan, remaining, waveDone);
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

        OwnerReadDemand.enterWaveDeferral();
        try {
            int submitted = 0;
            for (int w = 0; w < submitCount; w++) {
                WorkerPool.GenericHandle h = pool.submitGeneric(ignored -> workerBody.run(), NO_CANCEL);
                if (h != null) {
                    submitted++;
                }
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
                            e.tick();
                        }
                    }
                }
                return;
            }

            if (onHostThread && hostOverlapPrep != null) {
                hostOverlapPrep.run();
            }

            MinecraftServer server = level.getServer();
            Thread waiter = Thread.currentThread();
            waveDone.whenComplete((ignored, err) -> LockSupport.unpark(waiter));
            int spins = 0;
            long parkNanos = 10_000L;
            while (!waveDone.isDone()) {
                if (onHostThread) {
                    boolean serviced = OwnerReadDemand.service();
                    OwnerHostEventDispatch.service();
                    ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
                    if (!waveDone.isDone()) {
                        if (serviced) {
                            spins = 0;
                            parkNanos = 10_000L;
                            Thread.onSpinWait();
                        } else if (++spins < 32) {
                            Thread.onSpinWait();
                        } else {
                            LockSupport.parkNanos(parkNanos);
                            if (parkNanos < 250_000L) {
                                parkNanos = Math.min(250_000L, parkNanos << 1);
                            }
                        }
                    }
                } else {
                    if (++spins < 32) {
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(parkNanos);
                        if (parkNanos < 250_000L) {
                            parkNanos = Math.min(250_000L, parkNanos << 1);
                        }
                    }
                }
            }
            waveDone.join();
            if (onHostThread) {
                OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
            }
        } finally {
            OwnerReadDemand.exitWaveDeferral();
        }
    }

    private static int runActorChain(ServerLevel level, String worldId, WorkerPool pool,
                                     Entity[] entities, boolean[] resetNoAction,
                                     boolean[] inactiveTickFlags,
                                     boolean preAlreadyRan, boolean soloPost, int seatIdx,
                                     NativeWritePartitioner.Partition partition, int[] compIds,
                                     AtomicBoolean[] compFailed, int[] succHead, int[] succNext,
                                     int[] succTarget, AtomicInteger[] pendingDeps,
                                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                                     AtomicBoolean anyPortal, AtomicBoolean anyFailure,
                                     Throwable[] failures, boolean[] workerPostRan,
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
                        entity.tick();
                        if (!soloPost && !entity.isRemoved()
                                && ServerThreadOwnerPhase.dispatchWorkerPost(entity)) {
                            workerPostRan[cur] = true;
                        }
                    }
                } catch (Throwable thrown) {
                    failures[cur] = thrown;
                    anyFailure.set(true);
                    if (cf != null) {
                        cf.set(true);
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
                    OwnerRandomContext.exit();
                }
            }
            completed++;
            int nextLocal = -1;
            for (int e = succHead[cur]; e != -1; e = succNext[e]) {
                int succ = succTarget[e];
                if (pendingDeps[succ].decrementAndGet() == 0) {
                    if (nextLocal < 0) {
                        nextLocal = succ;
                    } else {
                        final int forked = succ;
                        WorkerPool.GenericHandle fh = pool.submitGeneric(ignored -> {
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
                                int done = runActorChain(level, worldId, pool, entities,
                                    resetNoAction, inactiveTickFlags, preAlreadyRan, soloPost, forked,
                                    partition, compIds, compFailed, succHead, succNext, succTarget,
                                    pendingDeps, sideEffects, fxBits, anyPortal, anyFailure,
                                    failures, workerPostRan, remaining, waveDone);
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
                        }, NO_CANCEL);
                        if (fh == null) {
                            completed += runActorChain(level, worldId, pool, entities,
                                resetNoAction, inactiveTickFlags, preAlreadyRan, soloPost, forked, partition,
                                compIds, compFailed, succHead, succNext, succTarget, pendingDeps,
                                sideEffects, fxBits, anyPortal, anyFailure, failures, workerPostRan, remaining,
                                waveDone);
                        }
                    }
                }
            }
            cur = nextLocal;
        }
        return completed;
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
