/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import io.izzel.arclight.common.prts.kernel.domain.tick.NaturalSpawnerParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LocalMobCapCalculator;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Consumer;

/** Batches eligible chunk random ticks and NaturalSpawner.spawnForChunk probes inside
 * ServerChunkCache.tickChunks and executes them across WorkerPool waves, while caching per-chunk
 * lookups during NaturalSpawner.createState. */
@Mixin(ServerChunkCache.class)
public abstract class PrtsServerChunkCacheTickChunksMixin {

    @Unique
    private static final Object PRTS_CHUNK_MISS = new Object();

    @Unique
    private static final java.lang.reflect.Field PRTS_FORCED_TICKETS_FIELD = prts$findForcedTicketsField();

    @Unique
    private static java.lang.reflect.Field prts$findForcedTicketsField() {
        try {
            java.lang.reflect.Field f = net.minecraft.server.level.DistanceManager.class.getDeclaredField("forcedTickets");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Unique
    private static it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<?> prts$forcedTicketsOf(
            net.minecraft.server.level.DistanceManager dm) {
        if (PRTS_FORCED_TICKETS_FIELD == null || dm == null) {
            return null;
        }
        try {
            Object v = PRTS_FORCED_TICKETS_FIELD.get(dm);
            return v instanceof it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<?> m && !m.isEmpty() ? m : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Shadow
    @Final
    public ServerLevel level;

    @Shadow
    @Final
    public ChunkMap chunkMap;

    @Shadow
    @Final
    Thread mainThread;

    @Shadow
    @Final
    private long[] lastChunkPos;

    @Shadow
    @Final
    private ChunkStatus[] lastChunkStatus;

    @Shadow
    @Final
    private ChunkAccess[] lastChunk;

    @Shadow
    private void storeInCache(long chunkPos, ChunkAccess chunk, ChunkStatus status) {
        throw new AssertionError();
    }

    @Shadow
    @Final
    private net.minecraft.server.level.DistanceManager distanceManager;

    @Shadow
    private long lastInhabitedUpdate;

    @Shadow
    private boolean spawnEnemies;

    @Shadow
    private boolean spawnFriendlies;

    @Shadow
    @javax.annotation.Nullable
    private NaturalSpawner.SpawnState lastSpawnState;

    @Unique
    private int prts$lastPollDmTick = Integer.MIN_VALUE;

    @Unique
    private int prts$earlyChunkMapTickAt = Integer.MIN_VALUE;

    @Unique
    private boolean prts$filteredHoldersActive;

    @Unique
    private it.unimi.dsi.fastutil.longs.LongOpenHashSet prts$unverifiedDirtyChunks;

    @Unique
    private boolean prts$fastTickChunksActive;

    @Unique
    private long prts$inhabitedDelta;

    @Unique
    private ChunkHolder[] prts$fastTickHolders;

    @Unique
    private ChunkHolder[] prts$broadcastHolders;

    @Unique
    private java.util.concurrent.CompletableFuture<Void> prts$pendingTrackerFuture;

    @Unique
    private java.util.concurrent.CompletableFuture<Void> prts$pendingFastLoopFuture;

    @Unique
    private ChunkHolder[] prts$preFastLoopHolders;

    @Unique
    private LevelChunk[] prts$preSpawnChunks;

    @Unique
    private LevelChunk[] prts$preRandChunks;

    @Unique
    private void prts$joinPendingFastLoop() {
        java.util.concurrent.CompletableFuture<Void> f = this.prts$pendingFastLoopFuture;
        if (f != null) {
            this.prts$pendingFastLoopFuture = null;
            f.join();
        }
    }

    @Unique
    private void prts$joinPendingTracker() {
        java.util.concurrent.CompletableFuture<Void> f = this.prts$pendingTrackerFuture;
        if (f != null) {
            this.prts$pendingTrackerFuture = null;
            MinecraftServer server = this.level.getServer();
            boolean onHost = server != null && Thread.currentThread() == server.getRunningThread();
            int spins = 0;
            while (!f.isDone()) {
                boolean served = io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .serviceFor((ServerChunkCache) (Object) this);
                if (onHost) {
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                        .drainWorkerSupportQueue(server);
                }
                if (!f.isDone()) {
                    if (served || ++spins < 32) {
                        Thread.onSpinWait();
                    } else {
                        java.util.concurrent.locks.LockSupport.parkNanos(25_000L);
                    }
                }
            }
            if (onHost) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueue(server);
            }
            f.join();
            if ((Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
                bridge.prts$finishParallelTracking();
            }
        }
    }

    // Under high player counts, skip redundant DistanceManager.runAllUpdates calls within the same
    // tick while always running ChunkMap.promoteChunkMap and ChunkMap.runGenerationTasks so chunk
    // generation stages advance immediately between ticks.
    @WrapMethod(method = "pollTask()Z")
    private boolean prts$throttlePollTaskDm(Operation<Boolean> original) {
        MinecraftServer server = this.level.getServer();
        if (!KernelSettings.entityParallel() || server == null || !server.isReady()
            || !server.isRunning() || this.level.players().size() < 16) {
            return original.call();
        }
        int tick = server.getTickCount();
        if (this.prts$lastPollDmTick == tick) {
            GameEventFastTrack.enterThrottledPollDm();
            try {
                return original.call();
            } finally {
                GameEventFastTrack.exitThrottledPollDm();
            }
        }
        this.prts$lastPollDmTick = tick;
        return original.call();
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "runDistanceManagerUpdates()Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/DistanceManager;runAllUpdates(Lnet/minecraft/server/level/ChunkMap;)Z"))
    private boolean prts$skipThrottledPollDm(net.minecraft.server.level.DistanceManager dm, ChunkMap map) {
        if (GameEventFastTrack.shouldSkipPollDm()) {
            return false;
        }
        return dm.runAllUpdates(map);
    }

    // Bound per-tick chunk unload processing under heavy server load so unload bursts do not spike
    // busy ticks; on lightly loaded servers and during shutdown let vanilla unload drain freely.
    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;tick(Ljava/util/function/BooleanSupplier;)V"))
    private void prts$boundChunkUnloadBudget(ChunkMap map, java.util.function.BooleanSupplier hasTime,
                                             Operation<Void> original) {
        java.util.function.BooleanSupplier effective = hasTime;
        MinecraftServer srv = this.level.getServer();
        if (KernelSettings.entityParallelFast() && srv != null && srv.isRunning()
            && (this.level.players().size() >= 16 || srv.getAverageTickTimeNanos() >= 25_000_000L)) {
            long deadline = System.nanoTime() + 1_500_000L;
            effective = () -> hasTime.getAsBoolean() && System.nanoTime() < deadline;
        }
        original.call(map, effective);
    }

    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;tick()V"))
    private void prts$skipAlreadyTickedChunkMap(ChunkMap map, Operation<Void> original) {
        MinecraftServer server = this.level.getServer();
        if (server != null && this.prts$earlyChunkMapTickAt == server.getTickCount()) {
            return;
        }
        original.call(map);
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;getChunks()Ljava/lang/Iterable;"))
    private Iterable<ChunkHolder> prts$iterateLiveTickingHolders(
            ChunkMap map, Operation<Iterable<ChunkHolder>> original) {
        if (KernelSettings.entityParallel()
            && this.level.tickRateManager().runsNormally()
            && !this.level.isDebug()
            && (Object) map instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
            ChunkHolder[] cachedRaw = this.prts$preFastLoopHolders != null
                ? this.prts$preFastLoopHolders : bridge.prts$tickingHoldersArray();
            io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
                io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool();
            if (cachedRaw != null && cachedRaw.length >= 512
                && pool != null && pool.accepting() && pool.count() >= 2) {
                // Fuse filtering, inhabitedTime, spawn/random-tick collection, and dirty-only
                // broadcast into one parallel pass at customSpawners, skipping ChunkAndHolder
                // allocation, Collections.shuffle, and serial re-iteration.
                this.prts$fastTickChunksActive = true;
                this.prts$fastTickHolders = cachedRaw;
                return java.util.Collections.emptyList();
            }
        }
        try {
            if (KernelSettings.entityOrChunkParallelFast()
                && (Object) map instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
                ChunkHolder[] cachedRaw = bridge.prts$tickingHoldersArray();
                if (cachedRaw != null && cachedRaw.length > 0) {
                    return java.util.Arrays.asList(cachedRaw);
                }
                Iterable<ChunkHolder> live = bridge.prts$tickingHolders();
                if (live.iterator().hasNext()) {
                    return live;
                }
            }
            return original.call(map);
        } finally {
            if ((Object) this.level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb) {
                wb.prts$joinPendingFluid();
            }
        }
    }

    @Inject(method = "tickChunks()V", at = @At("HEAD"))
    private void prts$beginRandomTickBatch(CallbackInfo ci) {
        this.prts$filteredHoldersActive = false;
        this.prts$unverifiedDirtyChunks = null;
        this.prts$fastTickChunksActive = false;
        this.prts$fastTickHolders = null;
        this.prts$broadcastHolders = null;
        this.prts$pendingFastLoopFuture = null;
        this.prts$preFastLoopHolders = null;
        this.prts$preSpawnChunks = null;
        this.prts$preRandChunks = null;
        this.prts$inhabitedDelta = this.level.getGameTime() - this.lastInhabitedUpdate;
        MinecraftServer server = this.level.getServer();
        if (server != null && KernelSettings.entityParallel()
            && (Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
            java.util.concurrent.CompletableFuture<Void> tf = bridge.prts$startParallelTrackingAsync();
            if (tf != null) {
                this.prts$pendingTrackerFuture = tf;
                this.prts$earlyChunkMapTickAt = server.getTickCount();
            }
        }
        NaturalSpawnerParallelRuntime.beginSpawnBatch(this.level);
        TickParallelRuntime.beginRandomTickBatch(this.level);
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/NaturalSpawner;createState(ILjava/lang/Iterable;Lnet/minecraft/world/level/NaturalSpawner$ChunkGetter;Lnet/minecraft/world/level/LocalMobCapCalculator;)Lnet/minecraft/world/level/NaturalSpawner$SpawnState;"))
    private NaturalSpawner.SpawnState prts$cacheCreateStateChunkGetter(
            int spawningChunkCount, Iterable<Entity> entities,
            NaturalSpawner.ChunkGetter chunkGetter, LocalMobCapCalculator calculator,
            Operation<NaturalSpawner.SpawnState> original) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return original.call(spawningChunkCount, entities, chunkGetter, calculator);
        }
            if (KernelSettings.entityParallel() && entities instanceof List<Entity> list && list.size() >= 256) {
                // Launch the read-mostly ticking-holder scan asynchronously so it overlaps with
                // NaturalSpawner.createStateParallel before customSpawners enqueues batches.
                if (this.level.tickRateManager().runsNormally()
                    && !this.level.isDebug()
                    && (Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge stBridge) {
                    ChunkHolder[] holders = stBridge.prts$tickingHoldersArray();
                    io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
                        io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool();
                    if (holders != null && holders.length >= 512
                        && pool != null && pool.accepting() && pool.count() >= 4) {
                        int total = holders.length;
                        ServerLevel lvl = this.level;
                        net.minecraft.server.level.DistanceManager dm = this.distanceManager;
                        net.minecraft.world.level.border.WorldBorder border = lvl.getWorldBorder();
                        boolean doMobSpawning = lvl.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)
                            && !lvl.players().isEmpty();
                        boolean trySpawn = doMobSpawning && (this.spawnEnemies || this.spawnFriendlies);
                        int randomTickSpeed = lvl.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
                        long inhabitedDelta = this.prts$inhabitedDelta;
                        LevelChunk[] spawnChunks = trySpawn ? new LevelChunk[total] : null;
                        LevelChunk[] randChunks = randomTickSpeed > 0 ? new LevelChunk[total] : null;
                        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<?> forcedTickets = prts$forcedTicketsOf(dm);
                        io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.GenericHandle h =
                            pool.submitGeneric(ignored -> pool.parallelFor(total, 256, (from, to) -> {
                                for (int i = from; i < to; i++) {
                                    ChunkHolder holder = holders[i];
                                    if (holder == null) {
                                        continue;
                                    }
                                    LevelChunk lc = holder.getTickingChunk();
                                    if (lc == null) {
                                        continue;
                                    }
                                    ChunkPos cp = lc.getPos();
                                    long key = cp.toLong();
                                    boolean forced = forcedTickets != null
                                        && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                                    boolean canTick = (stBridge.prts$anyPlayerCloseForSpawning(cp)
                                        && lvl.isNaturalSpawningAllowed(cp)) || forced;
                                    if (!canTick) {
                                        continue;
                                    }
                                    lc.incrementInhabitedTime(inhabitedDelta);
                                    if (spawnChunks != null && border.isWithinBounds(cp)) {
                                        spawnChunks[i] = lc;
                                    }
                                    if (randChunks != null && dm.inBlockTickingRange(key)) {
                                        randChunks[i] = lc;
                                    }
                                }
                            }), new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
                                @Override
                                public boolean cancelled() {
                                    return false;
                                }

                                @Override
                                public boolean cancel() {
                                    return false;
                                }
                            });
                        if (h != null) {
                            this.prts$preFastLoopHolders = holders;
                            this.prts$preSpawnChunks = spawnChunks;
                            this.prts$preRandChunks = randChunks;
                            this.prts$pendingFastLoopFuture = h.future();
                        }
                    }
                }
                PrtsChunkMapAccessor accessor = (PrtsChunkMapAccessor) this.chunkMap;
                NaturalSpawner.SpawnState parallel = NaturalSpawnerParallelRuntime.createStateParallel(
                    this.level,
                    list,
                    pos -> {
                        ChunkHolder holder = accessor.prts$visibleChunk(pos);
                        if (holder == null) {
                            return null;
                        }
                        LevelChunk tc = holder.getTickingChunk();
                        if (tc != null) {
                            return tc;
                        }
                        ChunkAccess loaded = holder.getChunkIfPresentUnchecked(ChunkStatus.FULL);
                        return loaded instanceof LevelChunk lc ? lc : null;
                    },
                    calculator,
                    () -> original.call(spawningChunkCount, List.of(), chunkGetter, calculator));
                if (parallel != null) {
                    return parallel;
                }
            }
            Long2ObjectOpenHashMap<Object> cache = new Long2ObjectOpenHashMap<>(512);
            LevelChunk[] captureBox = new LevelChunk[1];
            Consumer<LevelChunk> capture = chunk -> captureBox[0] = chunk;
            NaturalSpawner.ChunkGetter cached = (pos, consumer) -> {
                Object hit = cache.get(pos);
                if (hit == PRTS_CHUNK_MISS) {
                    return;
                }
                if (hit != null) {
                    consumer.accept((LevelChunk) hit);
                    return;
                }
                captureBox[0] = null;
                chunkGetter.query(pos, capture);
                LevelChunk found = captureBox[0];
                if (found != null) {
                    cache.put(pos, found);
                    consumer.accept(found);
                } else {
                    cache.put(pos, PRTS_CHUNK_MISS);
                }
            };
            return original.call(spawningChunkCount, entities, cached, calculator);
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/NaturalSpawner;spawnForChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/NaturalSpawner$SpawnState;ZZZ)V"))
    private void prts$enqueueOrSpawnForChunk(ServerLevel target, LevelChunk chunk,
                                             NaturalSpawner.SpawnState spawnState,
                                             boolean spawnFriendlies, boolean spawnEnemies,
                                             boolean spawnPassives, Operation<Void> original) {
        if (!NaturalSpawnerParallelRuntime.enqueueSpawnChunk(target, chunk, spawnState,
            spawnFriendlies, spawnEnemies, spawnPassives)) {
            original.call(target, chunk, spawnState, spawnFriendlies, spawnEnemies, spawnPassives);
        }
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;tickChunk(Lnet/minecraft/world/level/chunk/LevelChunk;I)V"))
    private void prts$enqueueOrTickChunk(ServerLevel target, LevelChunk chunk, int randomTickSpeed,
                                         Operation<Void> original) {
        if (!TickParallelRuntime.enqueueRandomTickChunk(target, chunk, randomTickSpeed)) {
            original.call(target, chunk, randomTickSpeed);
        }
    }

    @Inject(method = "tickChunks()V", at = @At(value = "CONSTANT", args = "stringValue=customSpawners"))
    private void prts$flushRandomTickBatchBeforeCustomSpawners(CallbackInfo ci) {
        if (this.prts$fastTickChunksActive) {
            this.prts$fastTickChunksActive = false;
            ChunkHolder[] holders = this.prts$fastTickHolders;
            this.prts$fastTickHolders = null;
            this.prts$broadcastHolders = holders;
            if (holders != null && holders.length > 0
                && (Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
                int total = holders.length;
                ServerLevel lvl = this.level;
                net.minecraft.server.level.DistanceManager dm = this.distanceManager;
                net.minecraft.world.level.border.WorldBorder border = lvl.getWorldBorder();
                NaturalSpawner.SpawnState spawnState = this.lastSpawnState;
                boolean doMobSpawning = lvl.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING)
                    && !lvl.players().isEmpty();
                boolean trySpawn = doMobSpawning && spawnState != null
                    && (this.spawnEnemies || this.spawnFriendlies);
                int randomTickSpeed = lvl.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING);
                long ticksPerAnimal = ((io.izzel.arclight.common.bridge.core.world.level.WorldBridge) lvl)
                    .bridge$ticksPerSpawnCategory().getLong(org.bukkit.entity.SpawnCategory.ANIMAL);
                long worldGameTime = lvl.getLevelData().getGameTime();
                boolean spawnPassives = ticksPerAnimal != 0L && worldGameTime % ticksPerAnimal == 0L;
                long inhabitedDelta = this.prts$inhabitedDelta;

                LevelChunk[] spawnChunks;
                LevelChunk[] randChunks;
                if (this.prts$pendingFastLoopFuture != null && this.prts$preFastLoopHolders == holders) {
                    this.prts$joinPendingFastLoop();
                    spawnChunks = trySpawn ? this.prts$preSpawnChunks : null;
                    randChunks = randomTickSpeed > 0 ? this.prts$preRandChunks : null;
                    this.prts$preFastLoopHolders = null;
                    this.prts$preSpawnChunks = null;
                    this.prts$preRandChunks = null;
                } else {
                    this.prts$joinPendingFastLoop();
                    this.prts$preFastLoopHolders = null;
                    this.prts$preSpawnChunks = null;
                    this.prts$preRandChunks = null;
                    spawnChunks = trySpawn ? new LevelChunk[total] : null;
                    randChunks = randomTickSpeed > 0 ? new LevelChunk[total] : null;
                    it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<?> forcedTickets = prts$forcedTicketsOf(dm);
                    io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
                        io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool();
                    if (pool != null && pool.accepting() && pool.count() >= 2) {
                        pool.parallelFor(total, 128, (from, to) -> {
                            for (int i = from; i < to; i++) {
                                ChunkHolder holder = holders[i];
                                if (holder == null) {
                                    continue;
                                }
                                LevelChunk lc = holder.getTickingChunk();
                                if (lc == null) {
                                    continue;
                                }
                                ChunkPos cp = lc.getPos();
                                long key = cp.toLong();
                                boolean forced = forcedTickets != null
                                    && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                                boolean canTick = (bridge.prts$anyPlayerCloseForSpawning(cp)
                                    && lvl.isNaturalSpawningAllowed(cp)) || forced;
                                if (!canTick) {
                                    continue;
                                }
                                lc.incrementInhabitedTime(inhabitedDelta);
                                if (spawnChunks != null && border.isWithinBounds(cp)) {
                                    spawnChunks[i] = lc;
                                }
                                if (randChunks != null && dm.inBlockTickingRange(key)) {
                                    randChunks[i] = lc;
                                }
                            }
                        });
                    } else {
                        for (int i = 0; i < total; i++) {
                            ChunkHolder holder = holders[i];
                            if (holder == null) {
                                continue;
                            }
                            LevelChunk lc = holder.getTickingChunk();
                            if (lc == null) {
                                continue;
                            }
                            ChunkPos cp = lc.getPos();
                            long key = cp.toLong();
                            boolean forced = forcedTickets != null
                                && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                            if ((bridge.prts$anyPlayerCloseForSpawning(cp) && lvl.isNaturalSpawningAllowed(cp))
                                || forced) {
                                lc.incrementInhabitedTime(inhabitedDelta);
                                if (spawnChunks != null && border.isWithinBounds(cp)) {
                                    spawnChunks[i] = lc;
                                }
                                if (randChunks != null && dm.inBlockTickingRange(key)) {
                                    randChunks[i] = lc;
                                }
                            }
                        }
                    }
                }
                if (spawnChunks != null) {
                    int offset = Math.floorMod((int) (worldGameTime * 2654435761L), total);
                    for (int k = 0; k < total; k++) {
                        int idx = k + offset;
                        if (idx >= total) {
                            idx -= total;
                        }
                        LevelChunk lc = spawnChunks[idx];
                        if (lc != null) {
                            NaturalSpawnerParallelRuntime.enqueueSpawnChunk(lvl, lc, spawnState,
                                this.spawnFriendlies, this.spawnEnemies, spawnPassives);
                        }
                    }
                }
                if (randChunks != null) {
                    for (int i = 0; i < total; i++) {
                        LevelChunk lc = randChunks[i];
                        if (lc != null) {
                            TickParallelRuntime.enqueueRandomTickChunk(lvl, lc, randomTickSpeed);
                        }
                    }
                }
            } else {
                if ((Object) this.level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb) {
                    wb.prts$joinPendingFluid();
                }
            }
            TickParallelRuntime.PreparedRandomBatch randPrep =
                TickParallelRuntime.startRandomTickSamplingAsync(this.level);
            NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level);
            if ((Object) this.level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb) {
                wb.prts$joinPendingFluid();
            }
            if (randPrep != null) {
                TickParallelRuntime.finishPreparedRandomTickBatch(this.level, randPrep);
            } else {
                TickParallelRuntime.finishRandomTickBatch(this.level);
            }
            this.prts$joinPendingTracker();
            return;
        }
        TickParallelRuntime.PreparedRandomBatch randPrep =
            TickParallelRuntime.startRandomTickSamplingAsync(this.level);
        NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level);
        if (randPrep != null) {
            TickParallelRuntime.finishPreparedRandomTickBatch(this.level, randPrep);
        } else {
            TickParallelRuntime.finishRandomTickBatch(this.level);
        }
        this.prts$joinPendingTracker();
    }

    @Unique
    private void prts$flushDirtyBroadcasts() {
        ChunkHolder[] holders = this.prts$broadcastHolders;
        if (holders == null) {
            if ((Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
                java.util.concurrent.ConcurrentLinkedQueue<ChunkHolder> dirtyQueue = bridge.prts$dirtyBroadcastHolders();
                if (dirtyQueue != null && !dirtyQueue.isEmpty()) {
                    dirtyQueue.clear();
                }
            }
            return;
        }
        this.prts$broadcastHolders = null;
        if ((Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
            java.util.concurrent.ConcurrentLinkedQueue<ChunkHolder> dirtyQueue = bridge.prts$dirtyBroadcastHolders();
            if (dirtyQueue != null) {
                ChunkHolder h;
                while ((h = dirtyQueue.poll()) != null) {
                    if ((Object) h instanceof TickParallelRuntime.DirtyBroadcastBridge db
                        && db.prts$isDirtyBroadcast()) {
                        LevelChunk lc = db.prts$peekTickingChunk();
                        if (lc != null) {
                            h.broadcastChanges(lc);
                        }
                    }
                }
                return;
            }
        }
        for (int i = 0, n = holders.length; i < n; i++) {
            ChunkHolder h = holders[i];
            if (h != null && (Object) h instanceof TickParallelRuntime.DirtyBroadcastBridge db
                && db.prts$isDirtyBroadcast()) {
                LevelChunk lc = db.prts$peekTickingChunk();
                if (lc != null) {
                    h.broadcastChanges(lc);
                }
            }
        }
    }

    @Inject(method = "tickChunks()V", at = @At(value = "CONSTANT", args = "stringValue=broadcast"))
    private void prts$broadcastDirtyHoldersOnly(CallbackInfo ci) {
        this.prts$flushDirtyBroadcasts();
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;isNaturalSpawningAllowed(Lnet/minecraft/world/level/ChunkPos;)Z"))
    private boolean prts$cachedIsNaturalSpawningAllowed(ServerLevel target, ChunkPos pos,
                                                        Operation<Boolean> original) {
        if (this.prts$filteredHoldersActive) {
            it.unimi.dsi.fastutil.longs.LongOpenHashSet denied = this.prts$unverifiedDirtyChunks;
            return denied == null || !denied.contains(pos.toLong());
        }
        return original.call(target, pos);
    }

    @WrapOperation(method = "tickChunks()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;anyPlayerCloseEnoughForSpawning(Lnet/minecraft/world/level/ChunkPos;)Z"))
    private boolean prts$cachedAnyPlayerCloseForSpawning(ChunkMap map, ChunkPos pos,
                                                         Operation<Boolean> original) {
        if (this.prts$filteredHoldersActive) {
            it.unimi.dsi.fastutil.longs.LongOpenHashSet denied = this.prts$unverifiedDirtyChunks;
            return denied == null || !denied.contains(pos.toLong());
        }
        return original.call(map, pos);
    }

    @Inject(method = "tickChunks()V", at = @At("RETURN"))
    private void prts$ensureRandomTickBatchClosed(CallbackInfo ci) {
        this.prts$filteredHoldersActive = false;
        this.prts$unverifiedDirtyChunks = null;
        this.prts$fastTickChunksActive = false;
        this.prts$fastTickHolders = null;
        this.prts$joinPendingFastLoop();
        this.prts$preFastLoopHolders = null;
        this.prts$preSpawnChunks = null;
        this.prts$preRandChunks = null;
        this.prts$flushDirtyBroadcasts();
        if ((Object) this.level instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.WorldTickBridge wb) {
            wb.prts$joinPendingFluid();
        }
        this.prts$joinPendingTracker();
        NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level);
        TickParallelRuntime.finishRandomTickBatch(this.level);
    }
}
