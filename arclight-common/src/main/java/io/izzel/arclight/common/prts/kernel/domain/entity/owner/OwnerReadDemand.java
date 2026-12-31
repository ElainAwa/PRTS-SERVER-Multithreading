/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsWaitSites;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/** Host-served and async-preheat bridge for off-thread chunk reads. Structure metadata misses
 * consult a concurrent read-only cache first and trigger urgent async preheat with a stackless
 * pending signal instead of dragging the server thread into synchronous cold generation. */
public final class OwnerReadDemand {

    /** Stackless control-flow signal raised when an off-thread structure query triggers urgent
     * background preheat instead of blocking the frame on synchronous cold chunk generation. */
    public static final class ColdChunkPendingSignal extends RuntimeException
        implements io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps.ControlledSignal {
        public static final ColdChunkPendingSignal INSTANCE = new ColdChunkPendingSignal();

        private ColdChunkPendingSignal() {
            super("cold chunk structure preheat pending", null, false, false);
        }

        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }

    /** Bridge implemented by TickingTracker and DistanceManager mixins to expose a monotonic
     * epoch bumped strictly when a chunk enters or leaves BLOCK_TICKING (< 33) range. */
    public interface TickingRangeEpochBridge {
        long prts$tickingRangeEpoch();

        default boolean prts$copyChangedTickingChunksSince(
                long sinceEpoch, it.unimi.dsi.fastutil.longs.LongOpenHashSet out) {
            return false;
        }
    }

    /** Recursively unwraps a {@link ColdChunkPendingSignal} from {@link net.minecraft.ReportedException},
     * cause chains, and suppressed exceptions with a bounded depth limit. */
    public static ColdChunkPendingSignal unwrapColdChunkPending(Throwable thrown) {
        return unwrapColdChunkPending(thrown, 0);
    }

    private static ColdChunkPendingSignal unwrapColdChunkPending(Throwable thrown, int depth) {
        if (thrown == null || depth > 8) {
            return null;
        }
        if (thrown instanceof ColdChunkPendingSignal cold) {
            return cold;
        }
        if (thrown instanceof net.minecraft.ReportedException re && re.getReport() != null) {
            Throwable reported = re.getReport().getException();
            if (reported != null && reported != thrown) {
                ColdChunkPendingSignal found = unwrapColdChunkPending(reported, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        Throwable cause = thrown.getCause();
        if (cause != null && cause != thrown) {
            ColdChunkPendingSignal found = unwrapColdChunkPending(cause, depth + 1);
            if (found != null) {
                return found;
            }
        }
        Throwable[] suppressed = thrown.getSuppressed();
        if (suppressed != null) {
            for (int i = 0; i < suppressed.length; i++) {
                Throwable s = suppressed[i];
                if (s != null && s != thrown) {
                    ColdChunkPendingSignal found = unwrapColdChunkPending(s, depth + 1);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    /** One demand with the identity a later continuation checks; no generation rejection here yet. */
    record Request(String worldId, long holderGeneration, String consumerSegment, long logicalTick,
                   int position, ServerChunkCache cache, int x, int z, ChunkStatus status,
                   boolean blocking, Thread waiter, CompletableFuture<ChunkAccess> future) {
    }

    private static final Logger LOGGER = LogManager.getLogger(OwnerReadDemand.class);
    private static final ConcurrentHashMap<ServerChunkCache, ConcurrentLinkedQueue<Request>> BY_CACHE =
        new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<Request> NULL_CACHE_REQUESTS =
        new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING_COUNT = new AtomicInteger();
    private static final ConcurrentHashMap<Thread, AtomicInteger> NON_PRIMARY_CACHE_OWNERS =
        new ConcurrentHashMap<>();
    private static final AtomicInteger ACTIVE_WAVE_DEFERRALS = new AtomicInteger();
    private static final ConcurrentLinkedQueue<Runnable> DEFERRED_LIFECYCLE_EVENTS =
        new ConcurrentLinkedQueue<>();
    private static final int STRUCTURE_CACHE_LIMIT = 4_096;
    private static final ConcurrentHashMap<ServerChunkCache, ConcurrentLongObjectMap<ChunkAccess>> STRUCTURE_CACHE =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ServerChunkCache, Set<Long>> IN_FLIGHT_PREHEAT =
        new ConcurrentHashMap<>();
    private static final AtomicLong ASYNC_STRUCTURE_HITS = new AtomicLong();
    private static final AtomicLong ASYNC_STRUCTURE_PREHEATS = new AtomicLong();
    private static final AtomicLong ASYNC_STRUCTURE_SIGNALS = new AtomicLong();
    private static final AtomicLong ASYNC_FULL_COLD_SIGNALS = new AtomicLong();
    private static volatile boolean ASYNC_COLD_DEMAND_V2 =
        !Boolean.getBoolean("arclight.prts.legacyBlockingColdDemand");
    private static final AtomicInteger PREHEAT_IN_FLIGHT = new AtomicInteger();
    private static volatile java.util.function.BiConsumer<String, Long> URGENT_CHUNK_MARK;
    private static volatile java.util.function.BiConsumer<String, Long> URGENT_CHUNK_UNMARK;
    private static volatile boolean MULTI_WORLD_BARRIER_ACTIVE;
    private static volatile boolean COOPERATIVE_WAIT_INSTALLED;

    static {
        installCooperativeWaitHooks();
    }

    private OwnerReadDemand() {
    }

    /** Installs the single process-wide cooperative pump and deferral hooks into CooperativeWait. */
    public static void installCooperativeWaitHooks() {
        if (COOPERATIVE_WAIT_INSTALLED) {
            return;
        }
        COOPERATIVE_WAIT_INSTALLED = true;
        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.installPrimaryThreadProbe(
            OwnerReadDemand::isPrimaryHostThread);
        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.installHostPump(() -> {
            boolean served = service();
            OwnerHostEventDispatch.service();
            ServerThreadOwnerPhase.drainWorkerSupportQueueIfHost();
            return served;
        });
        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.installWorkerPump(
            OwnerReadDemand::serviceOwnedByCurrentThread);
        io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.installWaveDeferralHooks(
            OwnerReadDemand::enterWaveDeferral,
            OwnerReadDemand::exitWaveDeferral);
    }

    /** Records that a non-primary world worker now owns a ServerChunkCache mainThread binding. */
    public static void noteCacheOwnerEntered(Thread thread) {
        if (thread != null) {
            NON_PRIMARY_CACHE_OWNERS.computeIfAbsent(thread, ignored -> new AtomicInteger())
                .incrementAndGet();
        }
    }

    /** Releases one ServerChunkCache ownership count for a non-primary world worker. */
    public static void noteCacheOwnerExited(Thread thread) {
        if (thread == null) {
            return;
        }
        NON_PRIMARY_CACHE_OWNERS.computeIfPresent(thread, (ignored, count) ->
            count.decrementAndGet() <= 0 ? null : count);
    }

    /** Fast check for whether {@code thread} currently owns any swapped ServerChunkCache. */
    public static boolean isThreadOwningAnyCache(Thread thread) {
        return thread != null && !NON_PRIMARY_CACHE_OWNERS.isEmpty()
            && NON_PRIMARY_CACHE_OWNERS.containsKey(thread);
    }

    /** Removes per-cache request queue, structure cache, and preheat tracking on dimension unload. */
    public static void evictCache(ServerChunkCache cache) {
        if (cache != null) {
            BY_CACHE.remove(cache);
            STRUCTURE_CACHE.remove(cache);
            IN_FLIGHT_PREHEAT.remove(cache);
        }
    }

    /** Evicts one unloaded chunk from the off-thread structure cache and preheat tracker. */
    public static void evictStructureChunk(ServerChunkCache cache, long chunkPos) {
        if (cache == null) {
            return;
        }
        ConcurrentLongObjectMap<ChunkAccess> map = STRUCTURE_CACHE.get(cache);
        if (map != null) {
            map.remove(chunkPos);
        }
        Set<Long> inFlight = IN_FLIGHT_PREHEAT.get(cache);
        if (inFlight != null) {
            inFlight.remove(chunkPos);
        }
    }

    /** Returns true while any hot parallel tick wave currently holds a lifecycle deferral. */
    public static boolean hasActiveWaveDeferral() {
        return ACTIVE_WAVE_DEFERRALS.get() > 0;
    }

    /** Records a chunk that has reached at least STRUCTURE_STARTS into the concurrent read cache. */
    public static void cacheStructureChunk(ServerChunkCache cache, int x, int z, ChunkAccess chunk) {
        if (cache == null || chunk == null) {
            return;
        }
        ConcurrentLongObjectMap<ChunkAccess> map =
            STRUCTURE_CACHE.computeIfAbsent(cache, ignored -> new ConcurrentLongObjectMap<>());
        if (map.size() >= STRUCTURE_CACHE_LIMIT) {
            STRUCTURE_CACHE.replace(cache, map, new ConcurrentLongObjectMap<>());
            map = STRUCTURE_CACHE.computeIfAbsent(cache, ignored -> new ConcurrentLongObjectMap<>());
        }
        map.put(ChunkPos.asLong(x, z), chunk);
    }

    /** Looks up a cached structure-stage chunk lock-free without touching the main thread. */
    public static ChunkAccess lookupStructureChunk(ServerChunkCache cache, int x, int z, ChunkStatus status) {
        if (cache == null || status == null) {
            return null;
        }
        ConcurrentLongObjectMap<ChunkAccess> map = STRUCTURE_CACHE.get(cache);
        if (map == null) {
            return null;
        }
        ChunkAccess cached = map.get(ChunkPos.asLong(x, z));
        if (cached != null && cached.getPersistedStatus().isOrAfter(status)) {
            ASYNC_STRUCTURE_HITS.incrementAndGet();
            return cached;
        }
        return null;
    }

    /** Looks up a cached structure-stage chunk lock-free; on a miss under async cold demand,
     * triggers deduplicated urgent background preheat and returns null without interrupting the tick. */
    public static ChunkAccess lookupOrPreheatStructureChunk(ServerChunkCache cache, int x, int z,
                                                            ChunkStatus status) {
        if (cache == null || status == null) {
            return null;
        }
        ChunkAccess cached = lookupStructureChunk(cache, x, z, status);
        if (cached != null) {
            return cached;
        }
        if (ASYNC_COLD_DEMAND_V2 && isStructureMetadataStatus(status)) {
            triggerUrgentStructurePreheat(cache, x, z, status);
        }
        return null;
    }

    public static void setAsyncColdDemandEnabled(boolean enabled) {
        ASYNC_COLD_DEMAND_V2 = enabled;
    }

    public static boolean isAsyncColdDemandEnabled() {
        return ASYNC_COLD_DEMAND_V2;
    }

    public static long asyncStructureHits() {
        return ASYNC_STRUCTURE_HITS.get();
    }

    public static long asyncStructurePreheats() {
        return ASYNC_STRUCTURE_PREHEATS.get();
    }

    public static long asyncStructureSignals() {
        return ASYNC_STRUCTURE_SIGNALS.get();
    }

    public static long asyncFullColdSignals() {
        return ASYNC_FULL_COLD_SIGNALS.get();
    }

    private static boolean isStructureMetadataStatus(ChunkStatus status) {
        return status == ChunkStatus.STRUCTURE_STARTS || status == ChunkStatus.STRUCTURE_REFERENCES;
    }

    /** Registers optional chunk-pipeline urgent promotion callbacks without cross-domain cyclic imports. */
    public static void installUrgentPreheatHooks(java.util.function.BiConsumer<String, Long> markUrgent,
                                                 java.util.function.BiConsumer<String, Long> unmarkUrgent) {
        URGENT_CHUNK_MARK = markUrgent;
        URGENT_CHUNK_UNMARK = unmarkUrgent;
    }

    private static boolean submitBoundedUrgentPreheat(Runnable task, Runnable onDrop) {
        var pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting()) {
            return false;
        }
        int workers = Math.max(1, pool.count());
        int cap = (workers <= 2 ? 1 : Math.max(1, (workers * 3) / 5)) + 2;
        while (true) {
            int cur = PREHEAT_IN_FLIGHT.get();
            if (cur >= cap) {
                return false;
            }
            if (PREHEAT_IN_FLIGHT.compareAndSet(cur, cur + 1)) {
                boolean ok = pool.submitFast(() -> {
                    try {
                        task.run();
                    } finally {
                        PREHEAT_IN_FLIGHT.decrementAndGet();
                    }
                }, () -> {
                    PREHEAT_IN_FLIGHT.decrementAndGet();
                    onDrop.run();
                });
                if (!ok) {
                    PREHEAT_IN_FLIGHT.decrementAndGet();
                }
                return ok;
            }
        }
    }

    private static void notifyUrgentMark(String worldId, long key, boolean mark) {
        var hook = mark ? URGENT_CHUNK_MARK : URGENT_CHUNK_UNMARK;
        if (hook != null) {
            hook.accept(worldId, key);
        }
    }

    private static void triggerUrgentStructurePreheat(ServerChunkCache cache, int x, int z,
                                                      ChunkStatus status) {
        long key = ChunkPos.asLong(x, z);
        Set<Long> inFlight = IN_FLIGHT_PREHEAT.computeIfAbsent(cache, ignored -> ConcurrentHashMap.newKeySet());
        if (!inFlight.add(key)) {
            return;
        }
        ASYNC_STRUCTURE_PREHEATS.incrementAndGet();
        String worldId = cache.getLevel().dimension().location().toString();
        notifyUrgentMark(worldId, key, true);
        Runnable schedule = () -> {
            try {
                cache.getChunkFuture(x, z, status, true).whenComplete((result, err) -> {
                    inFlight.remove(key);
                    notifyUrgentMark(worldId, key, false);
                    if (err == null && result != null && result.isSuccess()) {
                        ChunkAccess loaded = result.orElse(null);
                        if (loaded != null) {
                            cacheStructureChunk(cache, x, z, loaded);
                        }
                    }
                });
            } catch (Throwable ignored) {
                inFlight.remove(key);
                notifyUrgentMark(worldId, key, false);
            }
        };
        Runnable abandon = () -> {
            inFlight.remove(key);
            notifyUrgentMark(worldId, key, false);
        };
        if (!submitBoundedUrgentPreheat(schedule, abandon)) {
            abandon.run();
        }
    }

    /** Whether any parallel wave or multi-world barrier currently defers host-side callbacks. */
    public static boolean isWaveDeferralActive() {
        return ACTIVE_WAVE_DEFERRALS.get() > 0 || MULTI_WORLD_BARRIER_ACTIVE;
    }

    /** Marks entry into a parallel wave whose workers may hold mod locks while awaiting host chunk loads. */
    public static void enterWaveDeferral() {
        ACTIVE_WAVE_DEFERRALS.incrementAndGet();
    }

    /** Exits a parallel wave and flushes deferred chunk lifecycle events once no wave or multi-world barrier remains. */
    public static void exitWaveDeferral() {
        int remaining = ACTIVE_WAVE_DEFERRALS.updateAndGet(v -> v > 0 ? v - 1 : 0);
        if (remaining == 0 && !MULTI_WORLD_BARRIER_ACTIVE && canDrainDeferredOnCurrentThread()) {
            drainDeferredLifecycleQueue();
        }
    }

    /** Whether a MultiWorldTickRuntime parallel dimension barrier is currently active. */
    public static boolean isMultiWorldBarrierActive() {
        return MULTI_WORLD_BARRIER_ACTIVE;
    }

    /** Marks whether a MultiWorldTickRuntime parallel dimension barrier is active; flushes on exit. */
    public static void setMultiWorldBarrier(boolean active) {
        MULTI_WORLD_BARRIER_ACTIVE = active;
        if (!active && ACTIVE_WAVE_DEFERRALS.get() == 0 && canDrainDeferredOnCurrentThread()) {
            drainDeferredLifecycleQueue();
        }
    }

    /** Defers a post-load/post-unload chunk lifecycle event while parallel workers are active to prevent
     * AB-BA lock inversions between worker-held mod locks and host ChunkEvent listeners. */
    public static boolean deferChunkLifecycleIfInWave(Runnable action) {
        if (action == null || (ACTIVE_WAVE_DEFERRALS.get() == 0 && !MULTI_WORLD_BARRIER_ACTIVE)) {
            return false;
        }
        DEFERRED_LIFECYCLE_EVENTS.add(action);
        if (ACTIVE_WAVE_DEFERRALS.get() == 0 && !MULTI_WORLD_BARRIER_ACTIVE && canDrainDeferredOnCurrentThread()) {
            drainDeferredLifecycleQueue();
        }
        return true;
    }

    /** Drains any deferred chunk lifecycle callbacks once all parallel waves have completed. */
    public static void drainDeferredLifecycleEvents() {
        if (!DEFERRED_LIFECYCLE_EVENTS.isEmpty() && ACTIVE_WAVE_DEFERRALS.get() == 0
            && !MULTI_WORLD_BARRIER_ACTIVE && canDrainDeferredOnCurrentThread()) {
            drainDeferredLifecycleQueue();
        }
    }

    static void resetDeferralStateForTests() {
        ACTIVE_WAVE_DEFERRALS.set(0);
        MULTI_WORLD_BARRIER_ACTIVE = false;
        DEFERRED_LIFECYCLE_EVENTS.clear();
    }

    private static boolean canDrainDeferredOnCurrentThread() {
        return isPrimaryHostThread() || !OwnerHostEventDispatch.hasBoundHostThread();
    }

    private static void drainDeferredLifecycleQueue() {
        Runnable task;
        while ((task = DEFERRED_LIFECYCLE_EVENTS.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException failure) {
                LOGGER.error("Deferred chunk lifecycle listener threw an exception", failure);
            }
        }
    }

    /** Queues one read for a parked host and waits for its answer. Not registered as a wait point:
     * do not run it before the registration and continuation are separately authorized. */
    public static ChunkAccess await(ServerChunkCache cache, int x, int z, ChunkStatus status,
                                    boolean blocking) {
        PrtsWaitSites.begin(PrtsWaitSites.OWNER_READ_DEMAND);
        try {
            return await(cache, x, z, status, blocking, "", -1L, "", -1L, -1);
        } finally {
            PrtsWaitSites.end(PrtsWaitSites.OWNER_READ_DEMAND);
        }
    }

    /** The identity-carrying entry used by the owner side; the old short form delegates here. */
    static ChunkAccess await(ServerChunkCache cache, int x, int z, ChunkStatus status,
                             boolean blocking, String worldId, long holderGeneration,
                             String consumerSegment, long logicalTick, int position) {
        // A read node declared itself demand-free: the host is not pumping inside the wave, so a
        // demand would wait forever. The fence records the demand and refuses the node instead.
        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.fence(
            io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.Refusal
                .CHUNK_DEMAND);
        if (!blocking && cache != null) {
            return null;
        }
        // Contraption worker shards run under WorkerPool.parallelFor without host demand pumping;
        // abort blocking cold-chunk reads immediately so the shard resumes cleanly on the host.
        if (io.izzel.arclight.common.prts.support.PrtsModConcurrency.ContraptionSweptHelper.isWorkerApplyActive()
            && !isPrimaryHostThread()
            && !isThreadOwningAnyCache(Thread.currentThread())) {
            ASYNC_FULL_COLD_SIGNALS.incrementAndGet();
            throw ColdChunkPendingSignal.INSTANCE;
        }
        if (ASYNC_COLD_DEMAND_V2 && cache != null && isStructureMetadataStatus(status)) {
            ChunkAccess cached = lookupStructureChunk(cache, x, z, status);
            if (cached != null) {
                return cached;
            }
            if (!isPrimaryHostThread()
                && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()
                && (OwnerBodyMarker.active() || OwnerWorkerSideEffects.active() || ModWaveScope.active())) {
                triggerUrgentStructurePreheat(cache, x, z, status);
                ASYNC_STRUCTURE_SIGNALS.incrementAndGet();
                throw ColdChunkPendingSignal.INSTANCE;
            }
        }
        if (ASYNC_COLD_DEMAND_V2 && cache != null && status == ChunkStatus.FULL && blocking
            && !isPrimaryHostThread()
            && !isThreadOwningAnyCache(Thread.currentThread())
            && !io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()
            && (OwnerBodyMarker.active() || OwnerWorkerSideEffects.active() || ModWaveScope.active())) {
            ASYNC_FULL_COLD_SIGNALS.incrementAndGet();
            throw ColdChunkPendingSignal.INSTANCE;
        }
        Request request = enqueue(cache, x, z, status, blocking, worldId, holderGeneration,
            consumerSegment, logicalTick, position);
        CompletableFuture<ChunkAccess> future = request.future();
        Thread current = Thread.currentThread();
        if (isPrimaryHostThread()) {
            // Host thread may wait on a world-owner worker while servicing an escalated callback;
            // keep pumping host events and owned chunk demands to prevent H <-> W AB-BA deadlocks.
            int spins = 0;
            while (!future.isDone()) {
                boolean served = service();
                OwnerHostEventDispatch.service();
                ServerThreadOwnerPhase.drainWorkerSupportQueueIfHost();
                if (!future.isDone()) {
                    if (served) {
                        spins = 0;
                        Thread.onSpinWait();
                    } else if (++spins < 64) {
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(25_000L);
                    }
                }
            }
        } else if (isThreadOwningAnyCache(current)) {
            int spins = 0;
            while (!future.isDone()) {
                boolean served = serviceOwnedByCurrentThread();
                if (!future.isDone()) {
                    if (served) {
                        spins = 0;
                        Thread.onSpinWait();
                    } else if (++spins < 64) {
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(25_000L);
                    }
                }
            }
        }
        try {
            return future.join();
        } catch (java.util.concurrent.CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("owner chunk demand failed", cause);
        }
    }

    /** Enqueues one request without waiting; the identity fields travel with it. */
    static Request enqueue(ServerChunkCache cache, int x, int z, ChunkStatus status,
                           boolean blocking, String worldId, long holderGeneration,
                           String consumerSegment, long logicalTick, int position) {
        Request request = new Request(worldId == null ? "" : worldId, holderGeneration,
            consumerSegment == null ? "" : consumerSegment, logicalTick, position, cache, x, z,
            status, blocking, Thread.currentThread(), new CompletableFuture<>());
        if (cache == null) {
            NULL_CACHE_REQUESTS.add(request);
        } else {
            BY_CACHE.computeIfAbsent(cache, ignored -> new ConcurrentLinkedQueue<>()).add(request);
        }
        PENDING_COUNT.incrementAndGet();
        if ((Object) cache instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.ChunkCacheThreadBridge bridge) {
            Thread owner = bridge.prts$chunkMainThread();
            if (owner != null && owner != Thread.currentThread()) {
                LockSupport.unpark(owner);
            }
        }
        return request;
    }

    /** Serves queued reads for one ServerChunkCache when the current thread owns its mainThread. */
    public static boolean serviceFor(ServerChunkCache cache) {
        if (PENDING_COUNT.get() == 0 || cache == null || !isCurrentThreadOwner(cache)) {
            return false;
        }
        ConcurrentLinkedQueue<Request> queue = BY_CACHE.get(cache);
        return queue != null && !queue.isEmpty() && drainQueue(queue);
    }

    /** Serves queued reads only for ServerChunkCaches explicitly owned by the calling thread.
     * Safe for world-owner worker threads waiting inside nested parallel fan-outs. */
    public static boolean serviceOwnedByCurrentThread() {
        if (PENDING_COUNT.get() == 0 || BY_CACHE.isEmpty()) {
            return false;
        }
        Thread current = Thread.currentThread();
        boolean served = false;
        for (Map.Entry<ServerChunkCache, ConcurrentLinkedQueue<Request>> entry : BY_CACHE.entrySet()) {
            ConcurrentLinkedQueue<Request> queue = entry.getValue();
            if (!queue.isEmpty() && isStrictlyOwnedBy(entry.getKey(), current)) {
                if (drainQueue(queue)) {
                    served = true;
                }
            }
        }
        return served;
    }

    /** Serves all queued reads whose target ServerChunkCache is currently owned by this thread. */
    public static boolean service() {
        if (PENDING_COUNT.get() == 0) {
            return false;
        }
        boolean served = drainQueue(NULL_CACHE_REQUESTS);
        if (!BY_CACHE.isEmpty()) {
            for (Map.Entry<ServerChunkCache, ConcurrentLinkedQueue<Request>> entry : BY_CACHE.entrySet()) {
                ConcurrentLinkedQueue<Request> queue = entry.getValue();
                if (!queue.isEmpty() && isCurrentThreadOwner(entry.getKey())) {
                    if (drainQueue(queue)) {
                        served = true;
                    }
                }
            }
        }
        return served;
    }

    public static boolean pending() {
        return PENDING_COUNT.get() > 0;
    }

    /** Returns true when called on the primary server thread. */
    public static boolean isPrimaryHostThread() {
        if (OwnerHostEventDispatch.isPrimaryHostThread()) {
            return true;
        }
        try {
            return io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isStrictlyOwnedBy(ServerChunkCache cache, Thread thread) {
        if ((Object) cache instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.ChunkCacheThreadBridge bridge) {
            return bridge.prts$chunkMainThread() == thread;
        }
        return false;
    }

    private static boolean isCurrentThreadOwner(ServerChunkCache cache) {
        if (cache == null) {
            return true;
        }
        if ((Object) cache instanceof io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime.ChunkCacheThreadBridge bridge) {
            Thread owner = bridge.prts$chunkMainThread();
            return owner == null || owner == Thread.currentThread();
        }
        return true;
    }

    private static boolean drainQueue(ConcurrentLinkedQueue<Request> queue) {
        boolean served = false;
        Request request;
        while ((request = queue.poll()) != null) {
            PENDING_COUNT.decrementAndGet();
            served = true;
            try {
                request.future().complete(request.cache().getChunk(request.x(), request.z(),
                    request.status(), request.blocking()));
            } catch (Throwable failure) {
                request.future().completeExceptionally(failure);
            } finally {
                Thread waiter = request.waiter();
                if (waiter != null && waiter != Thread.currentThread()) {
                    LockSupport.unpark(waiter);
                }
            }
        }
        return served;
    }
}
