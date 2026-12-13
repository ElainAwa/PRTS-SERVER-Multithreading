/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import net.minecraft.CrashReport;
import net.minecraft.CrashReportCategory;
import net.minecraft.ReportedException;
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

    private static final int MIN_BATCH_ENTITIES = 512;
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
        final int serverTick;
        final Entity[] parallelArr;
        final int parallelCount;
        final int inactiveParallelCount;
        final OwnerWorkerSideEffects[] sideEffects;
        final AtomicLongArray fxBits;
        final AtomicBoolean anyPortal;
        final AtomicBoolean anyFailure;
        final Throwable[] failures;
        final Entity[] serialArr;
        final int serialCount;
        final io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
            preparedPlayerWave;

        PreparedWave(int serverTick, Entity[] parallelArr, int parallelCount,
                     int inactiveParallelCount,
                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                     AtomicBoolean anyPortal, AtomicBoolean anyFailure, Throwable[] failures,
                     Entity[] serialArr, int serialCount,
                     io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.PreparedPlayerWave
                         preparedPlayerWave) {
            this.serverTick = serverTick;
            this.parallelArr = parallelArr;
            this.parallelCount = parallelCount;
            this.inactiveParallelCount = inactiveParallelCount;
            this.sideEffects = sideEffects;
            this.fxBits = fxBits;
            this.anyPortal = anyPortal;
            this.anyFailure = anyFailure;
            this.failures = failures;
            this.serialArr = serialArr;
            this.serialCount = serialCount;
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
        if (!canHandle(level, tickList)) {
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
        if (!fastParallelDespawn && !onHostThread) {
            // When MobDespawnEvent listeners or Peaceful difficulty exist, checkDespawn must run
            // on the primary server thread before parallel entity bodies.
            return null;
        }

        boolean segmentsAdmitted = ServerThreadOwnerPhase.areRegionBatchSegmentsAdmitted();

        // 0 = skip / handled inline inactive, 1 = parallel eligible, 2 = serial on Server thread,
        // 3 = parallel eligible + reset Mob.noActionTime=0 on worker (fast checkDespawn)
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
        Entity[] serialArr = new Entity[serialTotal];
        int pOut = 0;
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
                } else if (d == 3) {
                    resetNoAction[pOut] = true;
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
        if (pOut > 0) {
            sideEffects = new OwnerWorkerSideEffects[pOut];
            fxBits = new AtomicLongArray((pOut + 63) >>> 6);
            anyPortal = new AtomicBoolean();
            anyFailure = new AtomicBoolean();
            failures = new Throwable[pOut];
            executeParallelWave(level, parallelArr, resetNoAction, pOut, pool, onHostThread,
                sideEffects, fxBits, anyPortal, anyFailure, failures);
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
        return new PreparedWave(serverTick, parallelArr, pOut, inactiveParallelTotal,
            sideEffects, fxBits, anyPortal, anyFailure, failures, serialArr, sOut,
            preparedPlayerWave);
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
            ServerThreadOwnerPhase.recordRegionBatchPreCount(totalParallel);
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
            BATCH_ENTITIES_SERIAL.addAndGet(wave.preparedPlayerWave.players().size() + sOut);
            io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                .finishPreparedPlayerEntityTicks(wave.preparedPlayerWave, vanillaTickAction::accept);
            for (int i = 0; i < sOut; i++) {
                Entity e = wave.serialArr[i];
                if (!e.isRemoved()) {
                    vanillaTickAction.accept(e);
                }
            }
        } else if (sOut > 0) {
            BATCH_ENTITIES_SERIAL.addAndGet(sOut);
            List<net.minecraft.server.level.ServerPlayer> parallelPlayers = null;
            List<Entity> serialOthers = null;
            if (sOut >= 8) {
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
                io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime
                    .runParallelPlayerEntityTicks(parallelPlayers, vanillaTickAction::accept);
                if (serialOthers != null) {
                    for (int i = 0, sn = serialOthers.size(); i < sn; i++) {
                        Entity e = serialOthers.get(i);
                        if (!e.isRemoved()) {
                            vanillaTickAction.accept(e);
                        }
                    }
                }
            } else {
                for (int i = 0; i < sOut; i++) {
                    Entity e = wave.serialArr[i];
                    if (!e.isRemoved()) {
                        vanillaTickAction.accept(e);
                    }
                }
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
                    || !ServerAiStepPrefixProgram.selectorsClear(v.goalSelector, v.targetSelector)) {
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
                                            boolean[] resetNoAction, int count, WorkerPool pool,
                                            boolean onHostThread,
                                            OwnerWorkerSideEffects[] sideEffects,
                                            AtomicLongArray fxBits, AtomicBoolean anyPortal,
                                            AtomicBoolean anyFailure, Throwable[] failures) {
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
        // LPT priority: place multi-actor conflict component roots ahead of singletons so
        // dependency chains start immediately instead of lengthening the wave tail.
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

        // Zero-parking work-stealing with batched remaining decrements and 3-tier dynamic
        // bulk -> 4 -> 1 claim sizing to flatten wave-tail skew.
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
                    int step = curPos < midThreshold ? bulkClaim : (curPos < fineThreshold ? 4 : 1);
                    int start = readyCursor.getAndAdd(step);
                    if (start >= finalReadyCount) {
                        break;
                    }
                    int end = Math.min(finalReadyCount, start + step);
                    int doneLocal = 0;
                    for (int p = start; p < end; p++) {
                        doneLocal += runActorChain(level, worldId, pool, entities, resetNoAction,
                            readyBuf[p], partition, compIds, compFailed, succHead, succNext,
                            succTarget, pendingDeps, sideEffects, fxBits, anyPortal, anyFailure,
                            failures, remaining, waveDone);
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
                    if (resetNoAction != null && resetNoAction[i] && e instanceof Mob mob) {
                        mob.setNoActionTime(0);
                    }
                    e.setOldPosAndRot();
                    e.tickCount++;
                    e.tick();
                }
            }
            return;
        }

        MinecraftServer server = level.getServer();
        int spins = 0;
        while (!waveDone.isDone()) {
            if (onHostThread) {
                boolean serviced = OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
                if (!waveDone.isDone()) {
                    if (serviced || spins < 64) {
                        spins++;
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(25_000L);
                    }
                }
            } else {
                if (spins < 32) {
                    spins++;
                    Thread.onSpinWait();
                } else {
                    LockSupport.parkNanos(25_000L);
                }
            }
        }
        waveDone.join();
        if (onHostThread) {
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
        }
    }

    private static int runActorChain(ServerLevel level, String worldId, WorkerPool pool,
                                     Entity[] entities, boolean[] resetNoAction, int seatIdx,
                                     NativeWritePartitioner.Partition partition, int[] compIds,
                                     AtomicBoolean[] compFailed, int[] succHead, int[] succNext,
                                     int[] succTarget, AtomicInteger[] pendingDeps,
                                     OwnerWorkerSideEffects[] sideEffects, AtomicLongArray fxBits,
                                     AtomicBoolean anyPortal, AtomicBoolean anyFailure,
                                     Throwable[] failures, AtomicInteger remaining,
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
                    if (resetNoAction != null && resetNoAction[cur] && entity instanceof Mob mob) {
                        mob.setNoActionTime(0);
                    }
                    entity.setOldPosAndRot();
                    entity.tickCount++;
                    entity.tick();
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
                                    resetNoAction, forked, partition, compIds, compFailed,
                                    succHead, succNext, succTarget, pendingDeps, sideEffects,
                                    fxBits, anyPortal, anyFailure, failures, remaining, waveDone);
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
                                resetNoAction, forked, partition, compIds, compFailed, succHead,
                                succNext, succTarget, pendingDeps, sideEffects, fxBits, anyPortal,
                                anyFailure, failures, remaining, waveDone);
                        }
                    }
                }
            }
            cur = nextLocal;
        }
        return completed;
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
