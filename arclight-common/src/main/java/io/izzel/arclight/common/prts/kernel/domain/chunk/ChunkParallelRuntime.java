/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.ChunkOwnerMaterializer;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.ChunkRegionLockTable;

import java.util.ConcurrentModificationException;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Coordinates production parallel chunk generation, region write locking, urgent main-thread wait
 * promotion, per-class worldgen circuit breaking, materialization deduplication, and entity-ticking
 * linkage across worlds.
 */
public final class ChunkParallelRuntime {

    /** SLO thresholds in nanoseconds matching chunk load, generation, and local send targets. */
    public static final long LOAD_DEADLINE_NS = 1_000_000_000L;
    public static final long GEN_DEADLINE_NS = 3_000_000_000L;
    public static final long SEND_SLO_NS = 100_000_000L;

    static {
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand.installUrgentPreheatHooks(
            (worldId, key) -> instance().markUrgent(worldId, key),
            (worldId, key) -> instance().unmarkUrgent(worldId, key));
    }

    /** Monotonic holder-generation bridge implemented by chunk holder mixins. */
    public interface HolderGeneration {
        long prts$holderGen();

        long prts$advanceHolderGen();

        default void prts$failIncompleteStatus(Object status) {
        }
    }

    /** Ref-counted close guard implemented by region file mixins for safe LRU eviction. */
    public interface RegionFilePin {
        boolean prts$pin();

        void prts$unpin();

        void prts$requestClose();
    }

    /** Concurrent region-file read bridge implemented by RegionFileStorageMixin. */
    public interface RegionReader {
        Object prts$readConcurrent(Object chunkPos) throws java.io.IOException;
    }

    /** World-id binding bridge for throttled chunk ticket priority queues. */
    public interface WorldScopedQueue {
        void prts$bindWorldId(String worldId);
    }

    /** Fast region existence and blender-scan bridge implemented by RegionFileStorageMixin. */
    public interface RegionScanner {
        boolean prts$regionExistsFast(int regionX, int regionZ);

        boolean prts$isKnownModernRegion(int regionX, int regionZ);

        java.util.BitSet prts$scanOldChunksInRegion(int regionX, int regionZ,
                                                    java.util.function.Predicate<Object> isOldChunk)
            throws java.io.IOException;
    }

    private static final class UrgentRegion {
        final int centerX;
        final int centerZ;
        final int radius;

        UrgentRegion(int centerX, int centerZ, int radius) {
            this.centerX = centerX;
            this.centerZ = centerZ;
            this.radius = radius;
        }
    }

    private static final UrgentRegion[] EMPTY_URGENT_REGIONS = new UrgentRegion[0];

    private static final class WorldState {
        final ChunkRegionLockTable lockTable = new ChunkRegionLockTable();
        final Set<Long> urgentChunks = ConcurrentHashMap.newKeySet();
        final Object urgentRegionLock = new Object();
        volatile UrgentRegion[] urgentRegions = EMPTY_URGENT_REGIONS;
        final ChunkOwnerMaterializer materializer = new ChunkOwnerMaterializer();
        final ConcurrentHashMap<Long, ChunkEntityLinkage> entityLinkages = new ConcurrentHashMap<>();
        final Object serialWorldGenLock = new Object();
    }

    private static final ChunkParallelRuntime INSTANCE = new ChunkParallelRuntime();
    private static final ThreadLocal<Boolean> INLINE_GEN = new ThreadLocal<>();

    /** Returns true while executing a worldgen step inside a ChunkColdExecutor worker thread. */
    public static boolean isInlineGenActive() {
        return Boolean.TRUE.equals(INLINE_GEN.get());
    }

    private final ConcurrentHashMap<String, WorldState> worlds = new ConcurrentHashMap<>();
    private final Set<Class<?>> quarantinedGenerators = ConcurrentHashMap.newKeySet();

    private final AtomicLong parallelStepsDispatched = new AtomicLong();
    private final AtomicLong parallelStepsCompleted = new AtomicLong();
    private final AtomicLong lockedStepsDispatched = new AtomicLong();
    private final AtomicLong urgentPromoted = new AtomicLong();
    private final AtomicLong circuitBreakerTrips = new AtomicLong();
    private final AtomicLong concurrentIoReads = new AtomicLong();
    private final AtomicLong packetBatchesOffloaded = new AtomicLong();
    private final AtomicLong loadDeadlineBreaches = new AtomicLong();
    private final AtomicLong genDeadlineBreaches = new AtomicLong();
    private final AtomicLong sendSloBreaches = new AtomicLong();
    private final AtomicLong materializedRegistered = new AtomicLong();
    private final AtomicLong materializedDuplicates = new AtomicLong();
    private final AtomicLong materializedStale = new AtomicLong();

    public static ChunkParallelRuntime instance() {
        return INSTANCE;
    }

    private WorldState world(String worldId) {
        return worlds.computeIfAbsent(worldId == null ? "" : worldId, ignored -> new WorldState());
    }

    /** Marks a chunk as urgently awaited by the server thread so queued generation promotes it. */
    public void markUrgent(String worldId, long chunkPos) {
        world(worldId).urgentChunks.add(chunkPos);
    }

    /** Clears an urgent main-thread wait marker once the blocking lookup completes. */
    public void unmarkUrgent(String worldId, long chunkPos) {
        WorldState state = worlds.get(worldId == null ? "" : worldId);
        if (state != null) {
            state.urgentChunks.remove(chunkPos);
        }
    }

    /** Marks a chunk neighborhood as urgently awaited by the server thread so its full generation
     * pyramid (including radius-8 STRUCTURE_STARTS/NOISE prerequisites) runs in the URGENT lane. */
    public Object markUrgentRadius(String worldId, int centerX, int centerZ, int radius) {
        WorldState state = world(worldId);
        UrgentRegion region = new UrgentRegion(centerX, centerZ, Math.max(0, radius));
        synchronized (state.urgentRegionLock) {
            UrgentRegion[] prev = state.urgentRegions;
            UrgentRegion[] next = java.util.Arrays.copyOf(prev, prev.length + 1);
            next[prev.length] = region;
            state.urgentRegions = next;
        }
        return region;
    }

    /** Removes a previously registered urgent neighborhood token once the blocking lookup completes. */
    public void unmarkUrgentRadius(String worldId, Object token) {
        if (token == null) {
            return;
        }
        WorldState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return;
        }
        synchronized (state.urgentRegionLock) {
            UrgentRegion[] prev = state.urgentRegions;
            int idx = -1;
            for (int i = 0; i < prev.length; i++) {
                if (prev[i] == token) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                return;
            }
            if (prev.length == 1) {
                state.urgentRegions = EMPTY_URGENT_REGIONS;
                return;
            }
            UrgentRegion[] next = new UrgentRegion[prev.length - 1];
            System.arraycopy(prev, 0, next, 0, idx);
            System.arraycopy(prev, idx + 1, next, idx, prev.length - idx - 1);
            state.urgentRegions = next;
        }
    }

    /** Returns whether the chunk is currently awaited urgently by the server thread. */
    public boolean isUrgent(String worldId, long chunkPos) {
        WorldState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return false;
        }
        UrgentRegion[] regions = state.urgentRegions;
        if (regions.length > 0) {
            int cx = (int) chunkPos;
            int cz = (int) (chunkPos >>> 32);
            for (int i = 0; i < regions.length; i++) {
                UrgentRegion r = regions[i];
                if (Math.abs(cx - r.centerX) <= r.radius && Math.abs(cz - r.centerZ) <= r.radius) {
                    return true;
                }
            }
        }
        return !state.urgentChunks.isEmpty() && state.urgentChunks.contains(chunkPos);
    }

    /** Classifies cold chunk work into URGENT, NEAR, or BACKGROUND priority lanes. */
    public ChunkColdExecutor.Priority classify(String worldId, long chunkPos, boolean nearPlayer) {
        if (isUrgent(worldId, chunkPos)) {
            urgentPromoted.incrementAndGet();
            return ChunkColdExecutor.Priority.URGENT;
        }
        return nearPlayer ? ChunkColdExecutor.Priority.NEAR : ChunkColdExecutor.Priority.BACKGROUND;
    }

    /** Returns whether the given generator class has been quarantined to serialized execution. */
    public boolean isQuarantined(Class<?> generatorClass) {
        return generatorClass != null && quarantinedGenerators.contains(generatorClass);
    }

    /** Quarantines a non-thread-safe generator class; returns true on its first quarantine event. */
    public boolean quarantine(Class<?> generatorClass) {
        if (generatorClass == null) {
            return false;
        }
        boolean added = quarantinedGenerators.add(generatorClass);
        if (added) {
            circuitBreakerTrips.incrementAndGet();
        }
        return added;
    }

    /** Identifies recoverable concurrency faults eligible for single-class quarantine and retry. */
    public static boolean isRecoverableConcurrencyFault(Throwable thrown) {
        Throwable cursor = thrown;
        while (cursor != null) {
            if (cursor instanceof Error) {
                return false;
            }
            if (cursor instanceof ConcurrentModificationException
                || cursor instanceof NullPointerException
                || cursor instanceof IndexOutOfBoundsException
                || cursor instanceof NoSuchElementException) {
                return true;
            }
            if (cursor instanceof IllegalStateException) {
                String msg = cursor.getMessage();
                if (msg != null && msg.contains("Parent chunk missing")) {
                    return false;
                }
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    /**
     * Dispatches one generation step onto the shared cold executor with optional multi-chunk write
     * locking and per-class circuit-breaker fallback. Returns null if the executor is unavailable.
     */
    public <T> CompletableFuture<T> dispatchStep(
            ChunkColdExecutor executor,
            String worldId,
            int chunkX,
            int chunkZ,
            int writeRadius,
            boolean nearPlayer,
            Class<?> generatorClass,
            Supplier<CompletableFuture<T>> stepWork,
            Runnable onFirstQuarantine) {
        return dispatchStepWithCause(executor, worldId, chunkX, chunkZ, writeRadius, nearPlayer, generatorClass,
            stepWork, onFirstQuarantine == null ? null : ignored -> onFirstQuarantine.run());
    }

    /**
     * Dispatches one generation step onto the shared cold executor with optional multi-chunk write
     * locking and per-class circuit-breaker fallback, reporting the triggering fault on first trip.
     */
    public <T> CompletableFuture<T> dispatchStepWithCause(
            ChunkColdExecutor executor,
            String worldId,
            int chunkX,
            int chunkZ,
            int writeRadius,
            boolean nearPlayer,
            Class<?> generatorClass,
            Supplier<CompletableFuture<T>> stepWork,
            Consumer<Throwable> onFirstQuarantine) {
        return dispatchStepWithScore(executor, worldId, chunkX, chunkZ, writeRadius, nearPlayer, 0,
            generatorClass, stepWork, onFirstQuarantine);
    }

    /**
     * Dispatches one generation step onto the shared cold executor with directional priority score,
     * optional multi-chunk write locking, and per-class circuit-breaker fallback.
     */
    public <T> CompletableFuture<T> dispatchStepWithScore(
            ChunkColdExecutor executor,
            String worldId,
            int chunkX,
            int chunkZ,
            int writeRadius,
            boolean nearPlayer,
            int priorityScore,
            Class<?> generatorClass,
            Supplier<CompletableFuture<T>> stepWork,
            Consumer<Throwable> onFirstQuarantine) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(stepWork, "stepWork");
        WorldState state = world(worldId);
        long chunkPos = ChunkRegionLockTable.pack(chunkX, chunkZ);
        ChunkColdExecutor.Priority priority = classify(worldId, chunkPos, nearPlayer);
        CompletableFuture<T> result = new CompletableFuture<>();
        long startedNs = System.nanoTime();
        parallelStepsDispatched.incrementAndGet();

        if (isQuarantined(generatorClass)) {
            boolean accepted = executor.submit(priority, priorityScore,
                () -> runSerialized(state, stepWork, result, startedNs));
            return accepted ? result : null;
        }

        if (writeRadius <= 0) {
            boolean accepted = executor.submit(priority, priorityScore,
                () -> runParallel(state, generatorClass, stepWork, result, null, startedNs, onFirstQuarantine));
            return accepted ? result : null;
        }

        lockedStepsDispatched.incrementAndGet();
        boolean urgent = priority == ChunkColdExecutor.Priority.URGENT;
        state.lockTable.acquireSquare(chunkX, chunkZ, writeRadius, urgent, lease -> {
            boolean accepted = executor.submit(priority, priorityScore,
                () -> runParallel(state, generatorClass, stepWork, result, lease, startedNs, onFirstQuarantine));
            if (!accepted) {
                lease.close();
                result.completeExceptionally(new IllegalStateException("ChunkColdExecutor unavailable"));
            }
        });
        return result;
    }

    private <T> void runSerialized(WorldState state, Supplier<CompletableFuture<T>> stepWork,
                                   CompletableFuture<T> out, long startedNs) {
        CompletableFuture<T> inner;
        Boolean prevInline = INLINE_GEN.get();
        INLINE_GEN.set(Boolean.TRUE);
        synchronized (state.serialWorldGenLock) {
            try {
                inner = stepWork.get();
            } catch (Throwable thrown) {
                finishStep(startedNs);
                out.completeExceptionally(thrown);
                return;
            } finally {
                if (prevInline == null) {
                    INLINE_GEN.remove();
                } else {
                    INLINE_GEN.set(prevInline);
                }
            }
        }
        bridgeInner(inner, out, null, startedNs);
    }

    private <T> void runParallel(WorldState state, Class<?> generatorClass,
                                 Supplier<CompletableFuture<T>> stepWork,
                                 CompletableFuture<T> out,
                                 ChunkRegionLockTable.Lease lease,
                                 long startedNs,
                                 Consumer<Throwable> onFirstQuarantine) {
        CompletableFuture<T> inner;
        Boolean prevInline = INLINE_GEN.get();
        INLINE_GEN.set(Boolean.TRUE);
        try {
            inner = stepWork.get();
        } catch (Throwable thrown) {
            if (prevInline == null) {
                INLINE_GEN.remove();
            } else {
                INLINE_GEN.set(prevInline);
            }
            if (generatorClass != null && isRecoverableConcurrencyFault(thrown)) {
                if (lease != null) {
                    lease.close();
                }
                if (quarantine(generatorClass) && onFirstQuarantine != null) {
                    try {
                        onFirstQuarantine.accept(thrown);
                    } catch (Throwable ignored) {
                    }
                }
                runSerialized(state, stepWork, out, startedNs);
                return;
            }
            if (lease != null) {
                lease.close();
            }
            finishStep(startedNs);
            out.completeExceptionally(thrown);
            return;
        }
        if (prevInline == null) {
            INLINE_GEN.remove();
        } else {
            INLINE_GEN.set(prevInline);
        }
        bridgeInner(inner, out, lease, startedNs);
    }

    private <T> void bridgeInner(CompletableFuture<T> inner, CompletableFuture<T> out,
                                 ChunkRegionLockTable.Lease lease, long startedNs) {
        if (inner == null) {
            if (lease != null) {
                lease.close();
            }
            finishStep(startedNs);
            out.complete(null);
            return;
        }
        if (inner.isDone()) {
            if (lease != null) {
                lease.close();
            }
            finishStep(startedNs);
            completeFrom(inner, out);
            return;
        }
        inner.whenComplete((value, error) -> {
            if (lease != null) {
                lease.close();
            }
            finishStep(startedNs);
            if (error != null) {
                out.completeExceptionally(error);
            } else {
                out.complete(value);
            }
        });
    }

    private static <T> void completeFrom(CompletableFuture<T> done, CompletableFuture<T> out) {
        done.whenComplete((value, error) -> {
            if (error != null) {
                out.completeExceptionally(error);
            } else {
                out.complete(value);
            }
        });
    }

    private void finishStep(long startedNs) {
        parallelStepsCompleted.incrementAndGet();
        if (System.nanoTime() - startedNs > GEN_DEADLINE_NS) {
            genDeadlineBreaches.incrementAndGet();
        }
    }

    /** Records a chunk materialization through ChunkOwnerMaterializer, rejecting stale or duplicate builds. */
    public ChunkOwnerMaterializer.Outcome recordMaterialization(
            String worldId, long worldIncarnation, long holderGen, long chunkPos, Object chunk) {
        WorldState state = world(worldId);
        ChunkOwnerMaterializer.Key key = new ChunkOwnerMaterializer.Key(
            Math.max(0L, worldIncarnation), Math.max(0L, holderGen), chunkPos);
        ChunkOwnerMaterializer.Built built = state.materializer.build(key, () -> chunk);
        if (built == null) {
            materializedStale.incrementAndGet();
            return new ChunkOwnerMaterializer.Outcome(ChunkOwnerMaterializer.Result.STALE_GENERATION, null);
        }
        ChunkOwnerMaterializer.Outcome outcome = state.materializer.register(built, ignored -> {});
        switch (outcome.result()) {
            case REGISTERED -> materializedRegistered.incrementAndGet();
            case DUPLICATE -> materializedDuplicates.incrementAndGet();
            case STALE_GENERATION -> materializedStale.incrementAndGet();
        }
        return outcome;
    }

    /** Marks a chunk as ENTITY_TICKING and binds its entity-due-set linkage. */
    public ChunkEntityLinkage onEntityTicking(String worldId, long worldIncarnation, long holderGen,
                                              long chunkPos, ChunkCompletionState completion) {
        WorldState state = world(worldId);
        completion.mark(Math.max(0L, holderGen), ChunkCompletionLayer.ENTITY_TICKING);
        ChunkEntityLinkage.Key key = new ChunkEntityLinkage.Key(
            Math.max(0L, worldIncarnation), Math.max(0L, holderGen), chunkPos);
        ChunkEntityLinkage linkage = new ChunkEntityLinkage(key, completion);
        ChunkEntityLinkage previous = state.entityLinkages.put(chunkPos, linkage);
        if (previous != null) {
            previous.unload();
        }
        return linkage;
    }

    /** Withdraws entity-due-set linkage and advances materializer generation on chunk demotion or unload. */
    public void onChunkUnloading(String worldId, long worldIncarnation, long newHolderGen, long chunkPos) {
        WorldState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return;
        }
        state.urgentChunks.remove(chunkPos);
        ChunkEntityLinkage linkage = state.entityLinkages.remove(chunkPos);
        if (linkage != null) {
            linkage.unload();
        }
        state.materializer.advanceGeneration(new ChunkOwnerMaterializer.Key(
            Math.max(0L, worldIncarnation), Math.max(0L, newHolderGen), chunkPos));
    }

    /** Returns the active entity linkage for a chunk, or null if not ENTITY_TICKING. */
    public ChunkEntityLinkage entityLinkage(String worldId, long chunkPos) {
        WorldState state = worlds.get(worldId == null ? "" : worldId);
        return state == null ? null : state.entityLinkages.get(chunkPos);
    }

    /** Drops per-world lock and materialization tables when a world closes. */
    public void unloadWorld(String worldId) {
        WorldState removed = worlds.remove(worldId == null ? "" : worldId);
        if (removed != null) {
            for (ChunkEntityLinkage linkage : removed.entityLinkages.values()) {
                linkage.unload();
            }
            removed.entityLinkages.clear();
        }
    }

    public void recordConcurrentIoRead(long elapsedNs) {
        concurrentIoReads.incrementAndGet();
        if (elapsedNs > LOAD_DEADLINE_NS) {
            loadDeadlineBreaches.incrementAndGet();
        }
    }

    public void recordPacketBatchOffload(long elapsedNs) {
        packetBatchesOffloaded.incrementAndGet();
        if (elapsedNs > SEND_SLO_NS) {
            sendSloBreaches.incrementAndGet();
        }
    }

    public ChunkRegionLockTable lockTable(String worldId) {
        return world(worldId).lockTable;
    }

    public long parallelStepsDispatched() {
        return parallelStepsDispatched.get();
    }

    public long parallelStepsCompleted() {
        return parallelStepsCompleted.get();
    }

    public long lockedStepsDispatched() {
        return lockedStepsDispatched.get();
    }

    public long urgentPromoted() {
        return urgentPromoted.get();
    }

    public long circuitBreakerTrips() {
        return circuitBreakerTrips.get();
    }

    public long concurrentIoReads() {
        return concurrentIoReads.get();
    }

    public long packetBatchesOffloaded() {
        return packetBatchesOffloaded.get();
    }

    public long loadDeadlineBreaches() {
        return loadDeadlineBreaches.get();
    }

    public long genDeadlineBreaches() {
        return genDeadlineBreaches.get();
    }

    public long sendSloBreaches() {
        return sendSloBreaches.get();
    }

    public long materializedRegistered() {
        return materializedRegistered.get();
    }

    public long materializedDuplicates() {
        return materializedDuplicates.get();
    }

    public long materializedStale() {
        return materializedStale.get();
    }

    /** Resets all state and counters; test use only. */
    public void reset() {
        worlds.clear();
        quarantinedGenerators.clear();
        parallelStepsDispatched.set(0L);
        parallelStepsCompleted.set(0L);
        lockedStepsDispatched.set(0L);
        urgentPromoted.set(0L);
        circuitBreakerTrips.set(0L);
        concurrentIoReads.set(0L);
        packetBatchesOffloaded.set(0L);
        loadDeadlineBreaches.set(0L);
        genDeadlineBreaches.set(0L);
        sendSloBreaches.set(0L);
        materializedRegistered.set(0L);
        materializedDuplicates.set(0L);
        materializedStale.set(0L);
    }
}
