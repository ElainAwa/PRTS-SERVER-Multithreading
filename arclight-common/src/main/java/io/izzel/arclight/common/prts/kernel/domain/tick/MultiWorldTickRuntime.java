/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/** Concurrent multi-world tick coordinator executing independent world-local phases
 * (scheduled block/fluid ticks, DistanceManager updates, NaturalSpawner, chunk random ticks,
 * chunk tracking broadcasts, and chunk unloads) in parallel across active ServerLevels on the
 * shared {@link WorkerPool}, while the primary server thread services host event/read channels. */
public final class MultiWorldTickRuntime {

    /** Bridge on Level to temporarily bind the owning world worker thread. */
    public interface LevelThreadBridge {
        Thread prts$swapLevelThread(Thread next);
    }

    /** Bridge on ServerChunkCache to temporarily bind the owning chunk-source thread. */
    public interface ChunkCacheThreadBridge {
        Thread prts$swapChunkMainThread(Thread next);

        Thread prts$chunkMainThread();
    }

    /** Bridge on ServerLevel to advance clock once, carry a unique world incarnation, and execute
     * world-local parallel phases. */
    public interface WorldTickBridge {
        long prts$worldIncarnation();

        void prts$advanceClockIfOwner(int serverTick);

        void prts$runParallelWorldCore(BooleanSupplier hasTimeLeft, int serverTick, int activeWorldCount);

        void prts$runParallelEntitiesOffHost(int serverTick);

        boolean prts$activationAlreadyDone(int serverTick);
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

    private static final class LaunchState {
        final List<ServerLevel> active;
        final CompletableFuture<Void>[] futures;
        final Throwable[] failures;
        final boolean[] yielded;
        int yieldedCount;

        @SuppressWarnings("unchecked")
        LaunchState(List<ServerLevel> active) {
            this.active = active;
            int n = active.size();
            this.futures = new CompletableFuture[n];
            this.failures = new Throwable[n];
            this.yielded = new boolean[n];
        }
    }

    private static volatile BooleanSupplier LEVEL_TICK_PRE_PROBE = () -> true;
    private static final AtomicLong WORLD_INCARNATIONS = new AtomicLong(1L);
    private static final AtomicLong PARALLEL_WORLD_TICKS = new AtomicLong();
    private static final AtomicLong WORLDS_DISPATCHED = new AtomicLong();
    private static final AtomicLong COMPAT_SERIAL_WORLDS = new AtomicLong();

    static {
        WorkerPool.installHostWaitPump(() -> {
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .drainWorkerSupportQueueIfHost();
        });
        WorkerPool.installWorkerWaitPump(OwnerReadDemand::serviceOwnedByCurrentThread);
    }

    private MultiWorldTickRuntime() {
    }

    /** Installs a live NeoForge LevelTickEvent.Pre listener probe (fail-closed default true). */
    public static void installLevelTickPreProbe(BooleanSupplier probe) {
        LEVEL_TICK_PRE_PROBE = probe == null ? () -> true : probe;
    }

    /** Returns true when any NeoForge mod listens to LevelTickEvent.Pre. */
    public static boolean hasLevelTickPreListeners() {
        return LEVEL_TICK_PRE_PROBE.getAsBoolean();
    }

    /** Allocates a monotonic incarnation ID for a ServerLevel instance so dynamic world unload and
     * same-name recreation (e.g. Multiverse/ASWM) never alias prior per-world state. */
    public static long nextWorldIncarnation() {
        return WORLD_INCARNATIONS.getAndIncrement();
    }

    /** Returns true when a ServerLevel is eligible for parallel dimension execution. Standard
     * ServerLevel instances (vanilla, Multiverse/ASWM, datapack and standard mod dimensions) enter
     * parallel execution; custom ServerLevel subclasses stay on COMPAT_SERIAL on the main thread. */
    public static boolean isParallelEligible(ServerLevel level) {
        return level != null && level.getClass() == ServerLevel.class;
    }

    /** Cleans up per-world runtime caches when a dynamic dimension unloads. */
    public static void onWorldUnload(ServerLevel level) {
        if (level == null) {
            return;
        }
        GameEventFastTrack.evictLevel(level);
        OwnerReadDemand.evictCache(level.getChunkSource());
        io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.evictWorld(level);
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime.evictWorld(level);
        io.izzel.arclight.common.prts.kernel.EntityDeclarationIntake.evictWorld(
            level.dimension().location().toString());
    }

    /** Runs world-local pre-entity phases concurrently across all eligible active ServerLevels. */
    public static void runParallelWorldPreTick(MinecraftServer server, BooleanSupplier hasTimeLeft) {
        if (!KernelSettings.entityParallel() || server == null) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        List<ServerLevel> active = new ArrayList<>(4);
        for (ServerLevel level : server.getAllLevels()) {
            if (level == null || (level.players().isEmpty() && level.getForcedChunks().isEmpty())) {
                continue;
            }
            if (isParallelEligible(level)) {
                active.add(level);
            } else {
                COMPAT_SERIAL_WORLDS.incrementAndGet();
            }
        }
        if (active.size() < 2) {
            return;
        }

        int serverTick = server.getTickCount();
        // Advance each independent clock owner (Overworld PrimaryLevelData and any Multiverse world
        // with tickTime=true) once on the primary thread before parallel dimension workers start.
        for (ServerLevel level : server.getAllLevels()) {
            if (level instanceof WorldTickBridge bridge) {
                bridge.prts$advanceClockIfOwner(serverTick);
            }
        }

        LaunchState state = new LaunchState(active);
        int worldCount = active.size();
        // Run the heaviest dimension inline on the primary server thread while all other active
        // dimensions run concurrently on WorkerPool, avoiding an idle parked host core and
        // eliminating cross-thread host hops for the heaviest world.
        int hostIdx = 0;
        int heaviestWeight = -1;
        for (int i = 0; i < worldCount; i++) {
            ServerLevel lvl = active.get(i);
            int weight = lvl.players().size() * 64 + lvl.getChunkSource().getLoadedChunksCount();
            if (weight > heaviestWeight) {
                heaviestWeight = weight;
                hostIdx = i;
            }
        }
        OwnerReadDemand.setMultiWorldBarrier(true);
        try {
            for (int i = 0; i < worldCount; i++) {
                if (i == hostIdx) {
                    state.futures[i] = CompletableFuture.completedFuture(null);
                    continue;
                }
                final int idx = i;
                final ServerLevel level = active.get(i);
                WorkerPool.GenericHandle handle = pool.submitGeneric(
                    ignored -> runWorldOnWorker(level, hasTimeLeft, serverTick, worldCount, state.failures, idx),
                    NO_CANCEL);
                if (handle != null) {
                    state.futures[i] = handle.future();
                } else {
                    runWorldInline(level, hasTimeLeft, serverTick, worldCount, state.failures, idx);
                    state.futures[i] = CompletableFuture.completedFuture(null);
                }
            }
            runWorldInline(active.get(hostIdx), hasTimeLeft, serverTick, worldCount, state.failures, hostIdx);

            PARALLEL_WORLD_TICKS.incrementAndGet();
            WORLDS_DISPATCHED.addAndGet(worldCount);
            awaitAllAndCheck(server, state);
        } finally {
            OwnerReadDemand.setMultiWorldBarrier(false);
        }
    }

    /** Executes {@code action} on the server's primary thread while temporarily restoring
     * {@code level}'s thread and chunk-source mainThread identity for the duration of the host call,
     * so NeoForge/mod lifecycle listeners that require the primary server thread or read chunks
     * execute safely without AB-BA deadlocks. */
    public static <T> T runOnHostWithLevel(ServerLevel level, java.util.function.Supplier<T> action) {
        if (level == null || io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread()
            || !OwnerUnitPermit.eventShape()) {
            return action.get();
        }
        Thread caller = Thread.currentThread();
        boolean callerOwnsChunk = (Object) level.getChunkSource() instanceof ChunkCacheThreadBridge cb
            && cb.prts$chunkMainThread() == caller;
        Thread hostThread = callerOwnsChunk && level.getServer() != null
            ? level.getServer().getRunningThread() : null;
        Thread priorLevel = null;
        Thread priorChunk = null;
        if (callerOwnsChunk && hostThread != null) {
            // Release worker cache ownership before parking on the host so the worker never
            // touches the chunk cache concurrently while the host executes the action.
            OwnerReadDemand.serviceFor(level.getChunkSource());
            if ((Object) level instanceof LevelThreadBridge lb) {
                priorLevel = lb.prts$swapLevelThread(hostThread);
            }
            if ((Object) level.getChunkSource() instanceof ChunkCacheThreadBridge cb) {
                priorChunk = cb.prts$swapChunkMainThread(hostThread);
                OwnerReadDemand.noteCacheOwnerExited(caller);
            }
        }
        try {
            return OwnerHostEventDispatch.callOnHost(action);
        } finally {
            if (priorChunk != null
                && (Object) level.getChunkSource() instanceof ChunkCacheThreadBridge cb) {
                cb.prts$swapChunkMainThread(priorChunk);
                OwnerReadDemand.noteCacheOwnerEntered(caller);
            }
            if (priorLevel != null && (Object) level instanceof LevelThreadBridge lb) {
                lb.prts$swapLevelThread(priorLevel);
            }
        }
    }

    /** Awaits this dimension's asynchronous parallel world core right before ServerLevel.tick runs. */
    public static void awaitWorldIfActive(ServerLevel level) {
        // Synchronous barrier completes before tickChildren iterates worlds, preserving exact order.
    }

    private static void awaitAllAndCheck(MinecraftServer server, LaunchState state) {
        int n = state.active.size();
        Thread waiter = Thread.currentThread();
        for (int i = 0; i < n; i++) {
            CompletableFuture<Void> f = state.futures[i];
            if (!f.isDone()) {
                f.whenComplete((ignored, err) -> java.util.concurrent.locks.LockSupport.unpark(waiter));
            }
            int spins = 0;
            long parkNanos = 50_000L;
            while (!f.isDone()) {
                boolean serviced = OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueue(server);
                if (!f.isDone()) {
                    if (serviced) {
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
            f.join();
        }
        OwnerReadDemand.service();
        OwnerHostEventDispatch.service();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
            .drainWorkerSupportQueue(server);
        for (int i = 0; i < n; i++) {
            if (state.failures[i] != null) {
                ServerLevel failed = state.active.get(i);
                CrashReport report = CrashReport.forThrowable(state.failures[i], "Exception ticking world");
                failed.fillReportDetails(report);
                throw new ReportedException(report);
            }
        }
    }

    private static void runWorldOnWorker(ServerLevel level, BooleanSupplier hasTimeLeft,
                                         int serverTick, int activeWorldCount,
                                         Throwable[] failures, int index) {
        Thread self = Thread.currentThread();
        WorkerPool.PrtsWorkerThread wt = self instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        String worldId = level.dimension().location().toString();
        Thread priorLevelThread = null;
        Thread priorChunkThread = null;
        if ((Object) level instanceof LevelThreadBridge lb) {
            priorLevelThread = lb.prts$swapLevelThread(self);
        }
        if ((Object) level.getChunkSource() instanceof ChunkCacheThreadBridge cb) {
            priorChunkThread = cb.prts$swapChunkMainThread(self);
            OwnerReadDemand.noteCacheOwnerEntered(self);
        }
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("world-tick:" + worldId);
        OwnerBodyMarker.enter();
        try {
            if ((Object) level instanceof WorldTickBridge bridge) {
                bridge.prts$runParallelWorldCore(hasTimeLeft, serverTick, activeWorldCount);
            }
        } catch (Throwable thrown) {
            failures[index] = thrown;
        } finally {
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            if (wt != null) {
                wt.clearChunkCache();
            }
            if ((Object) level.getChunkSource() instanceof ChunkCacheThreadBridge cb && priorChunkThread != null) {
                OwnerReadDemand.serviceFor(level.getChunkSource());
                cb.prts$swapChunkMainThread(priorChunkThread);
                OwnerReadDemand.noteCacheOwnerExited(self);
                java.util.concurrent.locks.LockSupport.unpark(priorChunkThread);
            }
            if ((Object) level instanceof LevelThreadBridge lb && priorLevelThread != null) {
                lb.prts$swapLevelThread(priorLevelThread);
            }
        }
        // Overlap per-world parallel entity waves across dimensions once world-core finishes
        // and level/chunk threads are restored to primary host identity (when no mod listens to
        // LevelTickEvent.Pre, so event ordering stays exact).
        if (failures[index] == null && !hasLevelTickPreListeners()
            && (Object) level instanceof WorldTickBridge bridge) {
            try {
                bridge.prts$runParallelEntitiesOffHost(serverTick);
            } catch (Throwable thrown) {
                failures[index] = thrown;
            }
        }
    }

    private static void runWorldInline(ServerLevel level, BooleanSupplier hasTimeLeft,
                                       int serverTick, int activeWorldCount,
                                       Throwable[] failures, int index) {
        try {
            if ((Object) level instanceof WorldTickBridge bridge) {
                bridge.prts$runParallelWorldCore(hasTimeLeft, serverTick, activeWorldCount);
            }
        } catch (Throwable thrown) {
            failures[index] = thrown;
        }
    }

    public static long parallelWorldTicks() {
        return PARALLEL_WORLD_TICKS.get();
    }

    public static long worldsDispatched() {
        return WORLDS_DISPATCHED.get();
    }
}
