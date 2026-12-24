/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.support.PrtsWaitSites;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/** Dormant host-served bridge for chunk reads an owner worker cannot serve itself: the worker queues
 * the request and parks on the future while the thread currently owning the target ServerChunkCache
 * runs the read. No read is cancelled or reordered, and a read the owner cannot serve fails the
 * future with the original throwable. */
public final class OwnerReadDemand {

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

    /** Removes per-cache request queue state when a dimension unloads. */
    public static void evictCache(ServerChunkCache cache) {
        if (cache != null) {
            BY_CACHE.remove(cache);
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

    private static boolean isPrimaryHostThread() {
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
