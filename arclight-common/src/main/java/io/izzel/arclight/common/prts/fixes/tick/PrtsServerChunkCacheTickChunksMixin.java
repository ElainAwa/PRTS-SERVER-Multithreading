/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import io.izzel.arclight.common.prts.kernel.domain.tick.GameEventFastTrack;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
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
import org.spongepowered.asm.mixin.Mutable;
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
public abstract class PrtsServerChunkCacheTickChunksMixin implements MultiWorldTickRuntime.ChunkCacheThreadBridge {

    @Unique
    private volatile Thread prts$ownerThread;

    @Override
    public Thread prts$swapChunkMainThread(Thread next) {
        Thread prior = this.mainThread;
        this.mainThread = next;
        this.prts$ownerThread = next;
        return prior;
    }

    @Override
    public Thread prts$chunkMainThread() {
        Thread owner = this.prts$ownerThread;
        return owner != null ? owner : this.mainThread;
    }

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
    @Mutable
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
    private ChunkHolder[] prts$lastTopologyHolders;

    @Unique
    private void prts$joinPendingFastLoop() {
        java.util.concurrent.CompletableFuture<Void> f = this.prts$pendingFastLoopFuture;
        if (f != null) {
            this.prts$pendingFastLoopFuture = null;
            io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.awaitFuture(f);
        }
    }

    @Unique
    private void prts$joinPendingTracker() {
        java.util.concurrent.CompletableFuture<Void> f = this.prts$pendingTrackerFuture;
        if (f != null) {
            this.prts$pendingTrackerFuture = null;
            MinecraftServer server = this.level.getServer();
            boolean onHost = server != null && Thread.currentThread() == server.getRunningThread();
            Thread waiter = Thread.currentThread();
            f.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
            int spins = 0;
            long parkNanos = 50_000L;
            while (!f.isDone()) {
                boolean served = io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .serviceFor((ServerChunkCache) (Object) this);
                if (onHost) {
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
                    io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                        .drainWorkerSupportQueue(server);
                }
                if (!f.isDone()) {
                    if (served) {
                        spins = 0;
                        parkNanos = 50_000L;
                        Thread.onSpinWait();
                    } else if (++spins < 32) {
                        Thread.onSpinWait();
                    } else {
                        java.util.concurrent.locks.LockSupport.parkNanos(parkNanos);
                        if (parkNanos < 500_000L) {
                            parkNanos = Math.min(500_000L, parkNanos << 1);
                        }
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

    @Unique
    private volatile boolean prts$deferChunkMapTick;

    @Unique
    private volatile boolean prts$chunkMapTickDeferred;

    @Override
    public void prts$setDeferChunkMapTick(boolean defer) {
        this.prts$deferChunkMapTick = defer;
        if (!defer) {
            this.prts$chunkMapTickDeferred = false;
        }
    }

    @Override
    public void prts$flushDeferredChunkMapTick() {
        this.prts$deferChunkMapTick = false;
        if (this.prts$chunkMapTickDeferred) {
            this.prts$chunkMapTickDeferred = false;
            if ((Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
                bridge.prts$tickTracker();
            }
        }
    }

    @WrapOperation(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ChunkMap;tick()V"))
    private void prts$skipAlreadyTickedChunkMap(ChunkMap map, Operation<Void> original) {
        if (this.prts$deferChunkMapTick && KernelSettings.entityParallel()) {
            this.prts$chunkMapTickDeferred = true;
            return;
        }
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
            ChunkHolder[] tickingHolders = bridge.prts$tickingHoldersArray();
            if (tickingHolders != null && tickingHolders != this.prts$lastTopologyHolders) {
                this.prts$lastTopologyHolders = tickingHolders;
                io.izzel.arclight.common.prts.kernel.domain.region.RegionTopologyWiring
                    .observeChunkHoldersAsync(
                        io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool(),
                        this.level.dimension().location().toString(),
                        tickingHolders);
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
                        java.util.concurrent.CompletableFuture<Void> fastLoopDone =
                            new java.util.concurrent.CompletableFuture<>();
                        boolean fastLoopSubmitted = pool.submitFast(() -> {
                            try {
                                pool.parallelFor(total, 256, (from, to) -> {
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
                                        boolean playerClose = stBridge.prts$anyPlayerCloseForSpawning(cp)
                                            && lvl.isNaturalSpawningAllowed(cp);
                                        boolean forced = !playerClose && forcedTickets != null
                                            && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                                        if (!playerClose && !forced) {
                                            continue;
                                        }
                                        lc.incrementInhabitedTime(inhabitedDelta);
                                        if (playerClose && spawnChunks != null && border.isWithinBounds(cp)) {
                                            spawnChunks[i] = lc;
                                        }
                                        if (randChunks != null && dm.inBlockTickingRange(key)) {
                                            randChunks[i] = lc;
                                        }
                                    }
                                });
                                fastLoopDone.complete(null);
                            } catch (Throwable thrown) {
                                fastLoopDone.completeExceptionally(thrown);
                            }
                        });
                        if (fastLoopSubmitted) {
                            this.prts$preFastLoopHolders = holders;
                            this.prts$preSpawnChunks = spawnChunks;
                            this.prts$preRandChunks = randChunks;
                            this.prts$pendingFastLoopFuture = fastLoopDone;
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
                                boolean playerClose = bridge.prts$anyPlayerCloseForSpawning(cp)
                                    && lvl.isNaturalSpawningAllowed(cp);
                                boolean forced = !playerClose && forcedTickets != null
                                    && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                                if (!playerClose && !forced) {
                                    continue;
                                }
                                lc.incrementInhabitedTime(inhabitedDelta);
                                if (playerClose && spawnChunks != null && border.isWithinBounds(cp)) {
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
                            boolean playerClose = bridge.prts$anyPlayerCloseForSpawning(cp)
                                && lvl.isNaturalSpawningAllowed(cp);
                            boolean forced = !playerClose && forcedTickets != null
                                && forcedTickets.get(key) instanceof java.util.Collection<?> c && !c.isEmpty();
                            if (playerClose || forced) {
                                lc.incrementInhabitedTime(inhabitedDelta);
                                if (playerClose && spawnChunks != null && border.isWithinBounds(cp)) {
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
            }
            // Pre-launch dirty broadcast packet encoding BEFORE random-tick/spawner fanout so
            // lightweight packet encoding does not sit behind 20ms+ FIFO tasks; always awaited
            // and sent on host before random-tick mutations begin.
            Runnable preBroadcastFinish = this.prts$captureAndLaunchDirtyBroadcasts(true);
            TickParallelRuntime.PreparedRandomBatch randPrep =
                TickParallelRuntime.startRandomTickSamplingAsync(this.level);
            boolean[] broadcastFinished = new boolean[1];
            Runnable overlapBroadcast = () -> {
                if (!broadcastFinished[0]) {
                    broadcastFinished[0] = true;
                    if (preBroadcastFinish != null) {
                        preBroadcastFinish.run();
                    } else {
                        this.prts$flushDirtyBroadcasts();
                    }
                }
            };
            try {
                NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level, overlapBroadcast,
                    randPrep == null ? null : randPrep.stealer());
            } finally {
                if (!broadcastFinished[0] && preBroadcastFinish != null) {
                    broadcastFinished[0] = true;
                    preBroadcastFinish.run();
                }
            }
            if (randPrep != null) {
                TickParallelRuntime.finishPreparedRandomTickBatch(this.level, randPrep);
            } else {
                TickParallelRuntime.finishRandomTickBatch(this.level);
            }
            this.prts$joinPendingTracker();
            return;
        }
        Runnable preBroadcastFinish = this.prts$captureAndLaunchDirtyBroadcasts(true);
        TickParallelRuntime.PreparedRandomBatch randPrep =
            TickParallelRuntime.startRandomTickSamplingAsync(this.level);
        boolean[] broadcastFinished = new boolean[1];
        Runnable overlapBroadcast = () -> {
            if (!broadcastFinished[0]) {
                broadcastFinished[0] = true;
                if (preBroadcastFinish != null) {
                    preBroadcastFinish.run();
                } else {
                    this.prts$flushDirtyBroadcasts();
                }
            }
        };
        try {
            NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level, overlapBroadcast,
                randPrep == null ? null : randPrep.stealer());
        } finally {
            if (!broadcastFinished[0] && preBroadcastFinish != null) {
                broadcastFinished[0] = true;
                preBroadcastFinish.run();
            }
        }
        if (randPrep != null) {
            TickParallelRuntime.finishPreparedRandomTickBatch(this.level, randPrep);
        } else {
            TickParallelRuntime.finishRandomTickBatch(this.level);
        }
        this.prts$joinPendingTracker();
    }

    @Unique
    private Runnable prts$captureAndLaunchDirtyBroadcasts(boolean keepHoldersForLaterPass) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            if (!keepHoldersForLaterPass) {
                this.prts$broadcastHolders = null;
            }
            return null;
        }
        ChunkHolder[] holders = this.prts$broadcastHolders;
        if (!keepHoldersForLaterPass) {
            this.prts$broadcastHolders = null;
        }
        java.util.ArrayList<ChunkHolder> dirtyHolders = null;
        java.util.ArrayList<LevelChunk> dirtyChunks = null;
        if ((Object) this.chunkMap instanceof SpatialTrackerGrid.SpatialTrackerBridge bridge) {
            java.util.concurrent.ConcurrentLinkedQueue<ChunkHolder> dirtyQueue = bridge.prts$dirtyBroadcastHolders();
            if (dirtyQueue != null) {
                ChunkHolder h;
                int drained = 0;
                while (drained++ < 65536 && (h = dirtyQueue.poll()) != null) {
                    if ((Object) h instanceof TickParallelRuntime.DirtyBroadcastBridge db) {
                        db.prts$clearBroadcastEnqueue();
                        if (db.prts$isDirtyBroadcast()) {
                            LevelChunk lc = db.prts$resolveBroadcastChunk();
                            if (lc != null) {
                                if (dirtyHolders == null) {
                                    dirtyHolders = new java.util.ArrayList<>(16);
                                    dirtyChunks = new java.util.ArrayList<>(16);
                                }
                                dirtyHolders.add(h);
                                dirtyChunks.add(lc);
                            }
                        }
                    }
                }
                return prts$prepareAsyncBroadcastBatch(dirtyHolders, dirtyChunks);
            }
        }
        if (holders == null) {
            return null;
        }
        for (int i = 0, n = holders.length; i < n; i++) {
            ChunkHolder h = holders[i];
            if (h != null && (Object) h instanceof TickParallelRuntime.DirtyBroadcastBridge db
                && db.prts$isDirtyBroadcast()) {
                LevelChunk lc = db.prts$resolveBroadcastChunk();
                if (lc != null) {
                    if (dirtyHolders == null) {
                        dirtyHolders = new java.util.ArrayList<>(16);
                        dirtyChunks = new java.util.ArrayList<>(16);
                    }
                    dirtyHolders.add(h);
                    dirtyChunks.add(lc);
                }
            }
        }
        return prts$prepareAsyncBroadcastBatch(dirtyHolders, dirtyChunks);
    }

    @Unique
    private Runnable prts$prepareAsyncBroadcastBatch(java.util.ArrayList<ChunkHolder> dirtyHolders,
                                                     java.util.ArrayList<LevelChunk> dirtyChunks) {
        int n = dirtyHolders == null ? 0 : dirtyHolders.size();
        if (n == 0) {
            return null;
        }
        io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
            io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool();
        if (n < 4 || pool == null || !pool.accepting() || pool.count() < 2) {
            return () -> {
                for (int i = 0; i < n; i++) {
                    dirtyHolders.get(i).broadcastChanges(dirtyChunks.get(i));
                }
            };
        }
        java.util.ArrayList<TickParallelRuntime.BroadcastSnapshot> snapshots = new java.util.ArrayList<>(n);
        java.util.ArrayList<TickParallelRuntime.BroadcastSnapshot> blockBuildList = new java.util.ArrayList<>(n);
        java.util.ArrayList<ChunkHolder> fallbackHolders = null;
        java.util.ArrayList<LevelChunk> fallbackChunks = null;
        for (int i = 0; i < n; i++) {
            ChunkHolder h = dirtyHolders.get(i);
            if ((Object) h instanceof TickParallelRuntime.DirtyBroadcastBridge db) {
                TickParallelRuntime.BroadcastSnapshot snap = db.prts$captureBroadcastSnapshot(dirtyChunks.get(i));
                if (snap != null) {
                    snapshots.add(snap);
                    if (snap.lightSnapshot != null
                        || (snap.sectionsSnap != null && snap.blockPlayers != null)) {
                        blockBuildList.add(snap);
                    }
                }
            } else {
                if (fallbackHolders == null) {
                    fallbackHolders = new java.util.ArrayList<>(4);
                    fallbackChunks = new java.util.ArrayList<>(4);
                }
                fallbackHolders.add(h);
                fallbackChunks.add(dirtyChunks.get(i));
            }
        }
        TickParallelRuntime.BroadcastAsyncHandle handle = blockBuildList.isEmpty()
            ? null : TickParallelRuntime.startBroadcastPacketsAsync(pool, blockBuildList);
        java.util.ArrayList<ChunkHolder> fbH = fallbackHolders;
        java.util.ArrayList<LevelChunk> fbC = fallbackChunks;
        return () -> {
            if (handle != null) {
                handle.await();
            }
            for (int i = 0, sn = snapshots.size(); i < sn; i++) {
                TickParallelRuntime.BroadcastSnapshot snap = snapshots.get(i);
                ((TickParallelRuntime.DirtyBroadcastBridge) (Object) snap.holder).prts$sendPreparedBroadcast(snap);
            }
            if (fbH != null) {
                for (int i = 0, fn = fbH.size(); i < fn; i++) {
                    fbH.get(i).broadcastChanges(fbC.get(i));
                }
            }
        };
    }

    @Unique
    private void prts$flushDirtyBroadcasts() {
        Runnable finish = this.prts$captureAndLaunchDirtyBroadcasts(false);
        if (finish != null) {
            finish.run();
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
        this.prts$joinPendingTracker();
        NaturalSpawnerParallelRuntime.finishSpawnBatch(this.level);
        TickParallelRuntime.finishRandomTickBatch(this.level);
    }
}
