/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.light;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Coordinates zero-allocation packed-coordinate light update batching, {@link LightConvergenceGate}
 * section convergence tracking, light-storm slice backpressure, and parallel block/sky light
 * engine execution across worlds.
 */
public final class LightParallelRuntime {

    /** Maximum unique block positions drained per light update slice to bound storm latency. */
    public static final int MAX_BLOCKS_PER_DRAIN = 4096;
    /** Pending dirty block threshold above which storm backpressure slices are counted. */
    public static final int STORM_THRESHOLD = 8192;

    /** Drained batch of deduplicated packed block coordinates and their pinned section solves. */
    public record DrainBatch(
            long[] blockPositions,
            List<LightConvergenceGate.Solve> solves,
            List<Long> chunkPositions,
            boolean morePending) {
    }

    private static final class WorldLightState {
        final LightConvergenceGate gate = new LightConvergenceGate();
        final AtomicLong revisionSeq = new AtomicLong();
        final Object dirtyLock = new Object();
        final LongLinkedOpenHashSet dirtyBlocks = new LongLinkedOpenHashSet();
        final ConcurrentHashMap<Long, Set<LightConvergenceGate.SectionKey>> activeDirtyChunks =
            new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, Set<Long>> chunkTrackedSections = new ConcurrentHashMap<>();
    }

    private static final LightParallelRuntime INSTANCE = new LightParallelRuntime();

    private final ConcurrentHashMap<String, WorldLightState> worlds = new ConcurrentHashMap<>();
    private final AtomicLong enqueuedBlockUpdates = new AtomicLong();
    private final AtomicLong dedupedBlockUpdates = new AtomicLong();
    private final AtomicLong convergedSolves = new AtomicLong();
    private final AtomicLong successorReschedules = new AtomicLong();
    private final AtomicLong staleSolvesRejected = new AtomicLong();
    private final AtomicLong stormBackpressureSlices = new AtomicLong();
    private final AtomicLong parallelDualSolves = new AtomicLong();
    private final AtomicLong halfLitDeferrals = new AtomicLong();

    public static LightParallelRuntime instance() {
        return INSTANCE;
    }

    private WorldLightState world(String worldId) {
        return worlds.computeIfAbsent(worldId == null ? "" : worldId, ignored -> new WorldLightState());
    }

    /** Packs section coordinates into the bit layout expected by {@link LightConvergenceGate#neighbours}. */
    public static long packSectionKey(int chunkX, int sectionY, int chunkZ) {
        return (chunkX & 0x3FFFFFL) | (((long) (chunkZ & 0x3FFFFFL)) << 22) | (((long) (sectionY & 0xFFFFFL)) << 44);
    }

    /** Packs chunk coordinates identically to {@code ChunkPos.asLong(x, z)}. */
    public static long packChunkPos(int chunkX, int chunkZ) {
        return (chunkX & 0xFFFFFFFFL) | ((chunkZ & 0xFFFFFFFFL) << 32);
    }

    /**
     * Enqueues a dirty block update using its packed {@code BlockPos.asLong()} coordinate without
     * allocating per-block tasks. Raises the section's dirty revision and invalidates horizontal
     * neighbours whenever the block sits on a chunk boundary.
     */
    public boolean enqueueDirtyBlock(String worldId, long worldIncarnation, long holderGen,
                                     int blockX, int blockY, int blockZ, long packedBlockPos) {
        WorldLightState state = world(worldId);
        boolean added;
        synchronized (state.dirtyLock) {
            added = state.dirtyBlocks.add(packedBlockPos);
        }
        if (!added) {
            dedupedBlockUpdates.incrementAndGet();
            return false;
        }
        enqueuedBlockUpdates.incrementAndGet();
        int chunkX = blockX >> 4;
        int sectionY = blockY >> 4;
        int chunkZ = blockZ >> 4;
        long chunkPos = packChunkPos(chunkX, chunkZ);
        long sectionPos = packSectionKey(chunkX, sectionY, chunkZ);
        long rev = state.revisionSeq.incrementAndGet();
        LightConvergenceGate.SectionKey key = new LightConvergenceGate.SectionKey(
            Math.max(0L, worldIncarnation), Math.max(0L, holderGen), sectionPos);
        state.gate.markDirty(key, rev);
        int localX = blockX & 15;
        int localZ = blockZ & 15;
        if (localX == 0 || localX == 15 || localZ == 0 || localZ == 15) {
            state.gate.boundaryInflow(sectionPos, rev);
        }
        state.activeDirtyChunks.computeIfAbsent(chunkPos, ignored -> ConcurrentHashMap.newKeySet()).add(key);
        state.chunkTrackedSections.computeIfAbsent(chunkPos, ignored -> ConcurrentHashMap.newKeySet()).add(sectionPos);
        return true;
    }

    /** Returns whether this world has queued packed block light updates awaiting drain. */
    public boolean hasPendingDirty(String worldId) {
        WorldLightState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return false;
        }
        synchronized (state.dirtyLock) {
            return !state.dirtyBlocks.isEmpty();
        }
    }

    /** Drains up to {@code maxBlocks} deduplicated packed block coordinates and pins section solves. */
    public DrainBatch drainBatch(String worldId, int maxBlocks) {
        WorldLightState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return null;
        }
        int limit = Math.max(1, maxBlocks);
        long[] drained;
        boolean morePending;
        synchronized (state.dirtyLock) {
            int size = state.dirtyBlocks.size();
            if (size == 0) {
                return null;
            }
            if (size >= STORM_THRESHOLD) {
                stormBackpressureSlices.incrementAndGet();
            }
            int take = Math.min(size, limit);
            drained = new long[take];
            for (int i = 0; i < take; i++) {
                drained[i] = state.dirtyBlocks.removeFirstLong();
            }
            morePending = !state.dirtyBlocks.isEmpty();
        }
        List<LightConvergenceGate.Solve> solves = new ArrayList<>();
        List<Long> chunks = new ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet seenChunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (long packed : drained) {
            int bx = (int) (packed >> 38);
            int bz = (int) ((packed << 26) >> 38);
            long chunkPos = packChunkPos(bx >> 4, bz >> 4);
            if (!seenChunks.add(chunkPos)) {
                continue;
            }
            Set<LightConvergenceGate.SectionKey> keys = state.activeDirtyChunks.get(chunkPos);
            if (keys == null) {
                continue;
            }
            boolean pinnedAny = false;
            for (LightConvergenceGate.SectionKey key : keys) {
                LightConvergenceGate.Solve solve = state.gate.beginSolve(key);
                if (solve != null) {
                    solves.add(solve);
                    pinnedAny = true;
                }
            }
            if (pinnedAny) {
                chunks.add(chunkPos);
            }
        }
        return new DrainBatch(drained, solves, chunks, morePending);
    }

    /**
     * Completes all section solves in a drained batch. Returns true if any section requires a
     * successor solve or more storm-queued blocks remain pending.
     */
    public boolean finishBatch(String worldId, DrainBatch batch) {
        if (batch == null) {
            return false;
        }
        WorldLightState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return false;
        }
        boolean needsReschedule = batch.morePending();
        for (LightConvergenceGate.Solve solve : batch.solves()) {
            LightConvergenceGate.Finish finish = state.gate.finishSolve(solve);
            switch (finish) {
                case CONVERGED -> {
                    convergedSolves.incrementAndGet();
                    removeSectionIfConverged(state, solve.key());
                }
                case SUCCESSOR_REQUIRED -> {
                    successorReschedules.incrementAndGet();
                    needsReschedule = true;
                }
                case STALE_GENERATION -> {
                    staleSolvesRejected.incrementAndGet();
                    removeSectionIfConverged(state, solve.key());
                }
            }
        }
        return needsReschedule;
    }

    private static void removeSectionIfConverged(WorldLightState state, LightConvergenceGate.SectionKey key) {
        long sectionPos = key.sectionPos();
        int chunkX = signExtend22((int) (sectionPos & 0x3FFFFFL));
        int chunkZ = signExtend22((int) ((sectionPos >> 22) & 0x3FFFFFL));
        long chunkPos = packChunkPos(chunkX, chunkZ);
        state.activeDirtyChunks.computeIfPresent(chunkPos, (k, set) -> {
            set.remove(key);
            return set.isEmpty() ? null : set;
        });
    }

    private static int signExtend22(int raw) {
        return (raw << 10) >> 10;
    }

    /** Returns true when a chunk currently has unconverged dirty light sections awaiting a solve. */
    public boolean isChunkHalfLit(String worldId, long chunkPos) {
        WorldLightState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return false;
        }
        Set<LightConvergenceGate.SectionKey> dirty = state.activeDirtyChunks.get(chunkPos);
        if (dirty == null || dirty.isEmpty()) {
            return false;
        }
        for (LightConvergenceGate.SectionKey key : dirty) {
            if (!state.gate.sendReady(key)) {
                return true;
            }
        }
        state.activeDirtyChunks.remove(chunkPos, dirty);
        return false;
    }

    /** Records a send deferral caused by an unconverged half-lit chunk. */
    public void noteHalfLitDeferral() {
        halfLitDeferrals.incrementAndGet();
    }

    /** Unloads all tracked sections for a chunk so late light solves from older holders are refused. */
    public void onChunkUnload(String worldId, long chunkPos) {
        WorldLightState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return;
        }
        state.activeDirtyChunks.remove(chunkPos);
        Set<Long> tracked = state.chunkTrackedSections.remove(chunkPos);
        if (tracked != null) {
            for (long sectionPos : tracked) {
                state.gate.unload(sectionPos);
            }
        }
    }

    /** Runs independent block and sky light engines concurrently when both have queued work. */
    public int runDualEngines(BooleanSupplier hasBlock, IntSupplier runBlock,
                              BooleanSupplier hasSky, IntSupplier runSky,
                              Executor parallelSubmitter) {
        Objects.requireNonNull(hasBlock, "hasBlock");
        Objects.requireNonNull(runBlock, "runBlock");
        Objects.requireNonNull(hasSky, "hasSky");
        Objects.requireNonNull(runSky, "runSky");
        boolean blockWork = hasBlock.getAsBoolean();
        boolean skyWork = hasSky.getAsBoolean();
        if (!blockWork && !skyWork) {
            return 0;
        }
        if (blockWork && skyWork && parallelSubmitter != null) {
            parallelDualSolves.incrementAndGet();
            CompletableFuture<Integer> skyFuture = CompletableFuture.supplyAsync(runSky::getAsInt, parallelSubmitter);
            int blockResult = runBlock.getAsInt();
            int skyResult = skyFuture.join();
            return blockResult + skyResult;
        }
        int total = 0;
        if (blockWork) {
            total += runBlock.getAsInt();
        }
        if (skyWork) {
            total += runSky.getAsInt();
        }
        return total;
    }

    /** Drops per-world light convergence tables when a world closes. */
    public void unloadWorld(String worldId) {
        worlds.remove(worldId == null ? "" : worldId);
    }

    public LightConvergenceGate gate(String worldId) {
        return world(worldId).gate;
    }

    public long enqueuedBlockUpdates() {
        return enqueuedBlockUpdates.get();
    }

    public long dedupedBlockUpdates() {
        return dedupedBlockUpdates.get();
    }

    public long convergedSolves() {
        return convergedSolves.get();
    }

    public long successorReschedules() {
        return successorReschedules.get();
    }

    public long staleSolvesRejected() {
        return staleSolvesRejected.get();
    }

    public long stormBackpressureSlices() {
        return stormBackpressureSlices.get();
    }

    public long parallelDualSolves() {
        return parallelDualSolves.get();
    }

    public long halfLitDeferrals() {
        return halfLitDeferrals.get();
    }

    /** Resets all state and counters; test use only. */
    public void reset() {
        worlds.clear();
        enqueuedBlockUpdates.set(0L);
        dedupedBlockUpdates.set(0L);
        convergedSolves.set(0L);
        successorReschedules.set(0L);
        staleSolvesRejected.set(0L);
        stormBackpressureSlices.set(0L);
        parallelDualSolves.set(0L);
        halfLitDeferrals.set(0L);
    }
}
