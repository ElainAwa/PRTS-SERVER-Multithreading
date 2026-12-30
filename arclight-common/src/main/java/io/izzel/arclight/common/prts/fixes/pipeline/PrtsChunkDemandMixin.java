/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Counts the demand side of the chunk cache: which chunk was asked for, whether the ask was
 * satisfied, and the futures it handed out with the moment each one completes. No ask is cancelled,
 * delayed or reordered; every count is read only while the demand tap is installed. */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.observe.MaterializedUnloadedReadings;
import io.izzel.arclight.common.prts.kernel.observe.UnloadedReadReadings;
import io.izzel.arclight.common.prts.support.PrtsChunkDemand;
import net.minecraft.Util;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.thread.BlockableEventLoop;
import net.minecraft.world.level.ChunkPos;
import io.izzel.arclight.common.prts.support.PrtsPipelineBatches;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** The two entries of the cache that answer a chunk request: the synchronous ask and the future. The
 * world comes from the cache's own level field, so a count can never be booked to the wrong one, and
 * the chunk each ask named is handed on with it: both coordinates are parameters the cache itself
 * turns into the chunk position it schedules, so the report needs no second lookup of the world. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ServerChunkCache.class)
public abstract class PrtsChunkDemandMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private Thread mainThread;

    @Shadow
    @Final
    private ChunkMap chunkMap;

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
    public abstract boolean pollTask();

    @Shadow
    @Nullable
    protected abstract ChunkHolder getVisibleChunkIfPresent(long chunkPos);

    @Shadow
    protected abstract void storeInCache(long chunkPos, @Nullable ChunkAccess chunk, ChunkStatus status);

    @Shadow
    protected abstract CompletableFuture<ChunkResult<ChunkAccess>> getChunkFutureMainThread(
        int x, int z, ChunkStatus status, boolean load);

    @org.spongepowered.asm.mixin.Unique
    private boolean prts$absentAtCall;

    /** One cache belongs to one level; the id is built once and read for every later ask. */
    @org.spongepowered.asm.mixin.Unique
    private static volatile java.lang.reflect.Field prts$currentlyLoadingField;

    @org.spongepowered.asm.mixin.Unique
    private static volatile boolean prts$currentlyLoadingResolved;

    @org.spongepowered.asm.mixin.Unique
    private String prts$cachedWorldId;

    @org.spongepowered.asm.mixin.Unique
    @Nullable
    private static ChunkAccess prts$currentlyLoading(ChunkHolder holder) {
        if (!prts$currentlyLoadingResolved) {
            try {
                java.lang.reflect.Field f = ChunkHolder.class.getField("currentlyLoading");
                f.setAccessible(true);
                prts$currentlyLoadingField = f;
            } catch (NoSuchFieldException ignored) {
                prts$currentlyLoadingField = null;
            }
            prts$currentlyLoadingResolved = true;
        }
        java.lang.reflect.Field f = prts$currentlyLoadingField;
        if (f == null) {
            return null;
        }
        try {
            return (ChunkAccess) f.get(holder);
        } catch (IllegalAccessException ignored) {
            return null;
        }
    }

    @org.spongepowered.asm.mixin.Unique
    private BlockableEventLoop<Runnable> prts$cachedMainLoop;

    @org.spongepowered.asm.mixin.Unique
    @SuppressWarnings("unchecked")
    private BlockableEventLoop<Runnable> prts$mainLoop() {
        BlockableEventLoop<Runnable> loop = prts$cachedMainLoop;
        if (loop == null) {
            try {
                for (java.lang.reflect.Field f : ServerChunkCache.class.getDeclaredFields()) {
                    if (BlockableEventLoop.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        loop = (BlockableEventLoop<Runnable>) f.get(this);
                        break;
                    }
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("unable to read ServerChunkCache mainThreadProcessor", e);
            }
            if (loop == null) {
                throw new IllegalStateException("ServerChunkCache mainThreadProcessor field not found");
            }
            prts$cachedMainLoop = loop;
        }
        return loop;
    }

    private String prts$worldId() {
        String cached = prts$cachedWorldId;
        if (cached == null) {
            cached = level.dimension().location().toString();
            prts$cachedWorldId = cached;
        }
        return cached;
    }

    @WrapMethod(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/ChunkAccess;")
    @Nullable
    private ChunkAccess prts$wrapGetChunk(int x, int z, ChunkStatus status, boolean blocking,
                                          Operation<ChunkAccess> original) {
        Thread current = Thread.currentThread();
        if (current != mainThread) {
            if (current instanceof PrtsChunkDemand.WorkerChunkCache wt && wt.chunkDemandActive()) {
                long chunkPos = ChunkPos.asLong(x, z);
                Object cached = wt.lookupChunkCache(this, chunkPos);
                if (cached != null) {
                    return (ChunkAccess) cached;
                }
                ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) chunkMap)
                    .prts$visibleChunk(chunkPos);
                if (holder != null) {
                    ChunkAccess loaded = holder.getChunkIfPresent(ChunkStatus.FULL);
                    if (loaded != null) {
                        wt.storeChunkCache(this, chunkPos, loaded);
                        return loaded;
                    }
                    if (status != ChunkStatus.FULL) {
                        ChunkAccess partial = holder.getChunkIfPresent(status);
                        if (partial != null) {
                            return partial;
                        }
                    }
                } else {
                    LevelChunk plotChunk = io.izzel.arclight.common.prts.support.PrtsSableBridge
                        .getPlotChunkNow(this.level, x, z);
                    if (plotChunk != null) {
                        wt.storeChunkCache(this, chunkPos, plotChunk);
                        return plotChunk;
                    }
                }
                if (!blocking) {
                    return null;
                }
                return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .await((ServerChunkCache) (Object) this, x, z, status, blocking);
            }
            if (io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.chunkDemand()) {
                long chunkPos = ChunkPos.asLong(x, z);
                ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) chunkMap)
                    .prts$visibleChunk(chunkPos);
                if (holder != null) {
                    ChunkAccess loaded = holder.getChunkIfPresent(status);
                    if (loaded != null) {
                        return loaded;
                    }
                } else {
                    LevelChunk plotChunk = io.izzel.arclight.common.prts.support.PrtsSableBridge
                        .getPlotChunkNow(this.level, x, z);
                    if (plotChunk != null) {
                        return plotChunk;
                    }
                }
                if (!blocking) {
                    return null;
                }
                return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .await((ServerChunkCache) (Object) this, x, z, status, blocking);
            }
            boolean workerOwnedMain =
                mainThread instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread;
            boolean primaryOnSwappedMain =
                io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
            if (KernelSettings.chunkParallelFast() || workerOwnedMain || primaryOnSwappedMain) {
                // Serve already-generated chunks lock-free from the immutable visibleChunkMap
                // snapshot so off-thread worldgen queries and host-escalated callbacks avoid
                // bouncing to the owning thread.
                long chunkPos = ChunkPos.asLong(x, z);
                ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) chunkMap)
                    .prts$visibleChunk(chunkPos);
                if (holder != null) {
                    ChunkAccess present = holder.getChunkIfPresent(status);
                    if (present != null) {
                        return present;
                    }
                }
            }
            if (workerOwnedMain || primaryOnSwappedMain) {
                if (!blocking) {
                    return null;
                }
                // MultiWorldTickRuntime bound mainThread to a world worker that pumps
                // OwnerReadDemand while parked in nested waves or host calls, not mainThreadProcessor.
                return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                    .await((ServerChunkCache) (Object) this, x, z, status, blocking);
            }
            return CompletableFuture.supplyAsync(
                () -> ((ServerChunkCache) (Object) this).getChunk(x, z, status, blocking), prts$mainLoop()).join();
        }
        // Main-thread hot fast path: serve already-resident chunks directly from the 4-slot L1
        // cache or visible holder before touching observer clocks, CHM counters, or synchronized
        // unloaded-read accounting. Only genuine cache misses enter the cold-demand path below.
        long chunkPos = ChunkPos.asLong(x, z);
        for (int i = 0; i < 4; i++) {
            if (chunkPos == this.lastChunkPos[i] && status == this.lastChunkStatus[i]) {
                ChunkAccess cached = this.lastChunk[i];
                if (cached != null || !blocking) {
                    return cached;
                }
            }
        }
        ChunkHolder visibleHolder = this.getVisibleChunkIfPresent(chunkPos);
        if (visibleHolder != null) {
            ChunkAccess present = visibleHolder.getChunkIfPresent(status);
            if (present != null) {
                this.storeInCache(chunkPos, present, status);
                return present;
            }
            ChunkAccess loading = prts$currentlyLoading(visibleHolder);
            if (loading != null) {
                return loading;
            }
        }
        boolean absent = visibleHolder == null || visibleHolder.getChunkIfPresent(ChunkStatus.FULL) == null;
        if (blocking) {
            if (UnloadedReadReadings.shouldCount(true, true, !absent)) {
                UnloadedReadReadings.noteColdLoad();
            }
        }
        boolean demandInstalled = PrtsChunkDemand.installed();
        if (demandInstalled) {
            PrtsChunkDemand.demandStarted(prts$worldId(), x, z, status.getName(), blocking);
        }
        ChunkAccess result = prts$getChunkMainThreadCold(x, z, chunkPos, status, blocking);
        if (result != null && (status == ChunkStatus.STRUCTURE_STARTS || status == ChunkStatus.STRUCTURE_REFERENCES)) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                .cacheStructureChunk((ServerChunkCache) (Object) this, x, z, result);
        }
        if (blocking && absent && result != null) {
            MaterializedUnloadedReadings.onSynchronousRead(prts$worldId(),
                chunkPos, true, true, true);
        }
        if (demandInstalled) {
            boolean satisfied = result != null && result.getPersistedStatus().isOrAfter(status);
            PrtsChunkDemand.demandFinished(prts$worldId(), status.getName(), blocking, satisfied);
        }
        return result;
    }

    @WrapMethod(method = "hasChunk(II)Z")
    private boolean prts$workerStrictHasChunk(int x, int z, Operation<Boolean> original) {
        Thread current = Thread.currentThread();
        if (current == this.mainThread
                || (!KernelSettings.entityOrChunkParallelFast() && !KernelSettings.modParallel())) {
            return original.call(x, z);
        }
        if ((current instanceof PrtsChunkDemand.WorkerChunkCache wt && wt.chunkDemandActive())
                || io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.chunkDemand()) {
            return ((ServerChunkCache) (Object) this).getChunkNow(x, z) != null;
        }
        return original.call(x, z);
    }

    @WrapMethod(method = "getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;")
    @Nullable
    private LevelChunk prts$wrapGetChunkNow(int x, int z, Operation<LevelChunk> original) {
        Thread current = Thread.currentThread();
        if (current == mainThread && !KernelSettings.entityOrChunkParallelFast()) {
            return original.call(x, z);
        }
        if (current != mainThread) {
            if (current instanceof PrtsChunkDemand.WorkerChunkCache wt && wt.chunkDemandActive()) {
                long chunkPos = ChunkPos.asLong(x, z);
                Object cached = wt.lookupChunkCache(this, chunkPos);
                if (cached instanceof LevelChunk levelChunk) {
                    return levelChunk;
                }
                ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) chunkMap).prts$visibleChunk(chunkPos);
                if (holder == null) {
                    LevelChunk plotChunk = io.izzel.arclight.common.prts.support.PrtsSableBridge
                        .getPlotChunkNow(this.level, x, z);
                    if (plotChunk != null) {
                        wt.storeChunkCache(this, chunkPos, plotChunk);
                    }
                    return plotChunk;
                }
                LevelChunk ticking = holder.getTickingChunk();
                if (ticking != null) {
                    wt.storeChunkCache(this, chunkPos, ticking);
                    return ticking;
                }
                ChunkAccess loaded = holder.getChunkIfPresent(ChunkStatus.FULL);
                if (loaded instanceof LevelChunk levelChunk) {
                    wt.storeChunkCache(this, chunkPos, levelChunk);
                    return levelChunk;
                }
                return null;
            }
            if (io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.chunkDemand()
                || io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread()) {
                long chunkPos = ChunkPos.asLong(x, z);
                ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) chunkMap).prts$visibleChunk(chunkPos);
                if (holder == null) {
                    return io.izzel.arclight.common.prts.support.PrtsSableBridge
                        .getPlotChunkNow(this.level, x, z);
                }
                LevelChunk ticking = holder.getTickingChunk();
                if (ticking != null) {
                    return ticking;
                }
                ChunkAccess loaded = holder.getChunkIfPresent(ChunkStatus.FULL);
                return loaded instanceof LevelChunk levelChunk ? levelChunk : null;
            }
            return null;
        }
        long chunkPos = ChunkPos.asLong(x, z);
        if (!KernelSettings.entityOrChunkParallelFast()) {
            this.level.getProfiler().incrementCounter("getChunkNow");
        }
        for (int i = 0; i < 4; i++) {
            if (chunkPos == this.lastChunkPos[i] && this.lastChunkStatus[i] == ChunkStatus.FULL) {
                ChunkAccess cached = this.lastChunk[i];
                return cached instanceof LevelChunk levelChunk ? levelChunk : null;
            }
        }
        ChunkHolder holder = this.getVisibleChunkIfPresent(chunkPos);
        if (holder == null) {
            return null;
        }
        ChunkAccess currentlyLoading = prts$currentlyLoading(holder);
        if (currentlyLoading instanceof LevelChunk levelChunk) {
            return levelChunk;
        }
        if (KernelSettings.entityOrChunkParallelFast()) {
            LevelChunk ticking = holder.getTickingChunk();
            if (ticking != null) {
                this.storeInCache(chunkPos, ticking, ChunkStatus.FULL);
                return ticking;
            }
        }
        ChunkAccess loaded = holder.getChunkIfPresent(ChunkStatus.FULL);
        if (loaded != null) {
            this.storeInCache(chunkPos, loaded, ChunkStatus.FULL);
            if (loaded instanceof LevelChunk levelChunk) {
                return levelChunk;
            }
        }
        return null;
    }

    @org.spongepowered.asm.mixin.Unique
    @Nullable
    private ChunkAccess prts$getChunkMainThreadCold(int x, int z, long chunkPos,
                                                    ChunkStatus status, boolean blocking) {
        ProfilerFiller profiler = this.level.getProfiler();
        profiler.incrementCounter("getChunk");
        profiler.incrementCounter("getChunkCacheMiss");
        boolean urgentMarked = blocking && KernelSettings.chunkParallel();
        String worldId = urgentMarked ? prts$worldId() : null;
        Object urgentToken = urgentMarked
            ? ChunkParallelRuntime.instance().markUrgentRadius(worldId, x, z, 8)
            : null;
        try {
            CompletableFuture<ChunkResult<ChunkAccess>> future =
                this.getChunkFutureMainThread(x, z, status, blocking);
            prts$mainLoop().managedBlock(future::isDone);
            ChunkResult<ChunkAccess> chunkResult = future.join();
            ChunkAccess loaded = chunkResult.orElse(null);
            if (loaded == null && blocking) {
                throw Util.pauseInIde(new IllegalStateException(
                    "Chunk not there when requested: " + chunkResult.getError()));
            }
            this.storeInCache(chunkPos, loaded, status);
            return loaded;
        } finally {
            if (urgentToken != null) {
                ChunkParallelRuntime.instance().unmarkUrgentRadius(worldId, urgentToken);
            }
        }
    }

    // Guarantee bounded main-thread chunk completion drain every tick even when MSPT >= 50ms,
    // preventing waitUntilNextTick()'s haveTime() gate from starving FULL completions and workers.
    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;Z)V", at = @At("RETURN"), require = 1)
    private void prts$drainChunkCompletionsBounded(java.util.function.BooleanSupplier hasTimeLeft,
                                                   boolean tickChunks,
                                                   org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if (!KernelSettings.chunkParallelFast() || Thread.currentThread() != this.mainThread) {
            return;
        }
        long deadline = System.nanoTime() + 6_000_000L;
        for (int i = 0; i < 64 && System.nanoTime() < deadline; i++) {
            if (!this.pollTask()) {
                break;
            }
        }
    }

    // The call's own name travels in a share: MixinExtras hands both handlers of one invocation the
    // same carrier, so two asks of one world and status keep their own name.
    @Inject(method = "getChunkFuture", at = @At("HEAD"))
    private void prts$futureOpened(int x, int z, ChunkStatus status, boolean load,
                                   CallbackInfoReturnable<CompletableFuture<ChunkResult<ChunkAccess>>> cir,
                                   @Share("prts$callToken") LocalLongRef callToken) {
        if (PrtsChunkDemand.installed()) {
            // A frame that never reaches this line reads the carrier's own start: no name.
            callToken.set(PrtsChunkDemand.demandDescriptorToken(prts$worldId(), x, z,
                status.getName(), load, PrtsPipelineBatches.currentTask()));
        }
    }

    @Inject(method = "getChunkFuture", at = @At("RETURN"))
    private void prts$futureTaken(int x, int z, ChunkStatus status, boolean load,
                                  CallbackInfoReturnable<CompletableFuture<ChunkResult<ChunkAccess>>> cir,
                                  @Share("prts$callToken") LocalLongRef callToken) {
        if (!PrtsChunkDemand.installed()) {
            return;
        }
        long token = callToken.get();
        long startedAt = PrtsChunkDemand.futureOpenedAt();
        // The early exit that was always here; a call with a stamp but no name still walks the chain.
        if (startedAt < 0L) {
            return;
        }
        CompletableFuture<ChunkResult<ChunkAccess>> future = cir.getReturnValue();
        String worldId = prts$worldId();
        String statusName = status.getName();
        PrtsChunkDemand.futureTaken(worldId, statusName, token);
        try {
            future.whenComplete((result, failure) -> PrtsChunkDemand.futureCompleted(worldId, statusName,
                startedAt, failure == null && result != null && result.isSuccess(), token));
        } catch (Throwable thrown) {
            // Told that the registration failed: nothing is promoted, and the error the host call
            // would have seen keeps travelling exactly as before this stage existed.
            PrtsChunkDemand.registrationConfirmed(worldId, statusName, token, false);
            throw thrown;
        }
        PrtsChunkDemand.registrationConfirmed(worldId, statusName, token, true);
    }
}