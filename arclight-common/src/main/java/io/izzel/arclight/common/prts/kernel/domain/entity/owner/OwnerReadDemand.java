/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.support.PrtsWaitSites;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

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
                   boolean blocking, CompletableFuture<ChunkAccess> future) {
    }

    private static final ConcurrentHashMap<ServerChunkCache, ConcurrentLinkedQueue<Request>> BY_CACHE =
        new ConcurrentHashMap<>();
    private static final ConcurrentLinkedQueue<Request> NULL_CACHE_REQUESTS =
        new ConcurrentLinkedQueue<>();
    private static final AtomicInteger PENDING_COUNT = new AtomicInteger();

    private OwnerReadDemand() {
    }

    /** Removes per-cache request queue state when a dimension unloads. */
    public static void evictCache(ServerChunkCache cache) {
        if (cache != null) {
            BY_CACHE.remove(cache);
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
        try {
            return request.future().join();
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
            status, blocking, new CompletableFuture<>());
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
            }
        }
        return served;
    }
}
