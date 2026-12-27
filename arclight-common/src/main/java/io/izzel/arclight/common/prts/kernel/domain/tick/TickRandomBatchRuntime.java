/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.random.SharedStream;
import io.izzel.arclight.common.prts.kernel.random.StreamKey;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BambooStalkBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CactusBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FungusBlock;
import net.minecraft.world.level.block.KelpBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Parallel random-tick sampling and chunk-neighborhood DAG execution backing TickParallelRuntime. */
final class TickRandomBatchRuntime {

    private TickRandomBatchRuntime() {
    }

    private static final int MIN_PARALLEL_RANDOM_CHUNKS = 32;
    private static final int MIN_DAG_PARALLEL_CHUNKS = 4;
    private static final ThreadLocal<TickParallelRuntime.RandomTickBatch> ACTIVE_RANDOM_BATCH = new ThreadLocal<>();
    private static final AtomicLong RANDOM_BATCHES_PARALLEL = new AtomicLong();
    private static final AtomicLong RANDOM_HITS_PARALLEL = new AtomicLong();

    record RandomHit(int x, int y, int z, boolean blockTick, boolean fluidTick,
                     boolean mainThreadOnly, boolean crossChunk) {
    }

    static final class ChunkSample {
        final LevelChunk chunk;
        boolean thunderHit;
        List<BlockPos> precipHits;
        List<RandomHit> parallelHits;
        List<RandomHit> mainThreadHits;

        ChunkSample(LevelChunk chunk) {
            this.chunk = chunk;
        }
    }

    /** Immutable chunk-neighborhood conflict DAG prebuilt on the finishing sampling worker. */
    static final class PrebuiltRandomDag {
        final List<ChunkSample> parallelSamples;
        final long[] chunkKeys;
        final int[] shardRadii;
        final long parallelHitsTotal;
        final FlatDagScheduler.Graph graph;

        PrebuiltRandomDag(List<ChunkSample> parallelSamples, long[] chunkKeys, int[] shardRadii,
                          long parallelHitsTotal, FlatDagScheduler.Graph graph) {
            this.parallelSamples = parallelSamples;
            this.chunkKeys = chunkKeys;
            this.shardRadii = shardRadii;
            this.parallelHitsTotal = parallelHitsTotal;
            this.graph = graph;
        }
    }

    static PrebuiltRandomDag buildRandomDagFromSamples(ChunkSample[] samples, int count) {
        List<ChunkSample> parallelSamples = new ArrayList<>(Math.min(count, 64));
        for (int i = 0; i < count; i++) {
            ChunkSample s = samples[i];
            if (s != null && s.parallelHits != null && !s.parallelHits.isEmpty()) {
                parallelSamples.add(s);
            }
        }
        int pCount = parallelSamples.size();
        if (pCount < MIN_DAG_PARALLEL_CHUNKS) {
            return null;
        }
        long[] chunkKeys = new long[pCount];
        int[] weights = new int[pCount];
        int[] shardRadii = new int[pCount];
        long totalHits = 0L;
        for (int i = 0; i < pCount; i++) {
            ChunkSample s = parallelSamples.get(i);
            chunkKeys[i] = s.chunk.getPos().toLong();
            int hits = s.parallelHits.size();
            weights[i] = hits;
            totalHits += hits;
            shardRadii[i] = computeRandomChunkWriteRadius(s.parallelHits);
        }
        FlatDagScheduler.Graph graph =
            FlatDagScheduler.Graph.buildHeterogeneousChunkNeighborhood(chunkKeys, weights, shardRadii);
        return new PrebuiltRandomDag(parallelSamples, chunkKeys, shardRadii, totalHits, graph);
    }


    /** Opens a random-tick collection batch for ServerChunkCache.tickChunks when parallel is enabled. */
    static boolean beginRandomTickBatch(ServerLevel level) {
        if (!KernelSettings.entityParallel() || level == null || TickParallelRuntime.active()
            || ACTIVE_RANDOM_BATCH.get() != null) {
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }
        ACTIVE_RANDOM_BATCH.set(new TickParallelRuntime.RandomTickBatch(level));
        return true;
    }

    /** Enqueues a chunk into the active random-tick batch instead of running tickChunk serially. */
    static boolean enqueueRandomTickChunk(ServerLevel level, LevelChunk chunk, int randomTickSpeed) {
        TickParallelRuntime.RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return false;
        }
        batch.add(chunk, randomTickSpeed);
        return true;
    }


    /** Launches the read-only random-tick sampling pass asynchronously so it overlaps with
     * NaturalSpawner.finishSpawnBatch before the 9-color mutation waves run. */
    static TickParallelRuntime.PreparedRandomBatch startRandomTickSamplingAsync(ServerLevel level) {
        TickParallelRuntime.RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return null;
        }
        List<LevelChunk> chunks = batch.chunks;
        int count = chunks.size();
        int speed = batch.randomTickSpeed;
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_RANDOM_CHUNKS || speed <= 0 || pool == null
            || !pool.accepting() || pool.count() < 3) {
            return null;
        }
        ACTIVE_RANDOM_BATCH.remove();
        LevelChunk[] chunkArr = chunks.toArray(new LevelChunk[count]);
        String worldId = level.dimension().location().toString();
        long seed = level.getSeed();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> worldStreams =
            TickParallelRuntime.RANDOM_STREAMS.computeIfAbsent(worldId,
                ignored -> new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<>());
        boolean raining = level.isRaining();
        boolean thundering = raining && level.isThundering();
        int thunderChance = thunderChanceOf(level);
        ChunkSample[] samples = new ChunkSample[count];
        FluidState emptyFluid = net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();

        int grain = 32;
        int totalSlices = (count + grain - 1) / grain;
        AtomicInteger cursor = new AtomicInteger(0);
        AtomicInteger remaining = new AtomicInteger(totalSlices);
        CompletableFuture<Void> samplingDone = new CompletableFuture<>();
        final TickParallelRuntime.PreparedRandomBatch[] batchHolder =
            new TickParallelRuntime.PreparedRandomBatch[1];
        java.util.function.BooleanSupplier sliceStealer = () -> {
            int s = cursor.getAndIncrement();
            if (s >= totalSlices) {
                return false;
            }
            int from = s * grain;
            int to = Math.min(count, from + grain);
            try {
                for (int i = from; i < to; i++) {
                    ChunkSample hit = sampleChunk(chunkArr[i], worldStreams, seed, worldId, speed,
                        raining, thundering, thunderChance, emptyFluid);
                    if (hit != null) {
                        samples[i] = hit;
                    }
                }
            } catch (Throwable t) {
                samplingDone.completeExceptionally(t);
                throw t;
            } finally {
                if (remaining.decrementAndGet() == 0) {
                    if (!samplingDone.isCompletedExceptionally()) {
                        try {
                            PrebuiltRandomDag prebuilt = buildRandomDagFromSamples(samples, count);
                            TickParallelRuntime.PreparedRandomBatch holder = batchHolder[0];
                            if (holder != null) {
                                holder.prebuiltDag = prebuilt;
                            }
                        } catch (Throwable ignored) {
                            // Fall back to host-side graph construction if prebuild fails.
                        }
                    }
                    samplingDone.complete(null);
                }
            }
            return true;
        };
        TickParallelRuntime.PreparedRandomBatch prepared =
            new TickParallelRuntime.PreparedRandomBatch(level, worldId, samples, count, samplingDone, sliceStealer);
        batchHolder[0] = prepared;
        int workers = Math.min(Math.max(1, pool.count() / 2), totalSlices);
        int submitted = pool.submitFastFanout(workers, () -> {
            while (sliceStealer.getAsBoolean()) {
                // Drain slices until exhausted.
            }
        });
        if (submitted == 0) {
            while (sliceStealer.getAsBoolean()) {
                // Run inline when worker pool cannot accept tasks.
            }
        }
        return prepared;
    }

    /** Joins an overlapping random-tick sampling wave and executes the 9-color disjoint mutation waves. */
    static void finishPreparedRandomTickBatch(ServerLevel level, TickParallelRuntime.PreparedRandomBatch prepared) {
        if (prepared == null || prepared.level != level) {
            return;
        }
        if (!prepared.samplingDone.isDone()) {
            java.util.function.BooleanSupplier stealer =
                WorkerPool.hostStealParallelWorkEnabled() ? prepared.stealer : null;
            io.izzel.arclight.common.prts.kernel.dispatch.CooperativeWait.awaitFuture(
                prepared.samplingDone, true, true, stealer);
        } else {
            prepared.samplingDone.join();
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        executeSampledRandomBatch(level, prepared.worldId, prepared.samples, prepared.count, pool,
            prepared.prebuiltDag);
    }

    /** Flushes the active random-tick batch via two-stage parallel sampling + 9-color disjoint waves. */
    static void finishRandomTickBatch(ServerLevel level) {
        TickParallelRuntime.RandomTickBatch batch = ACTIVE_RANDOM_BATCH.get();
        if (batch == null || batch.level != level) {
            return;
        }
        ACTIVE_RANDOM_BATCH.remove();
        List<LevelChunk> chunks = batch.chunks;
        int count = chunks.size();
        int speed = batch.randomTickSpeed;
        if (count == 0) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().ensurePool();
        if (count < MIN_PARALLEL_RANDOM_CHUNKS || speed <= 0 || pool == null
            || !pool.accepting() || pool.count() <= 1) {
            for (int i = 0; i < count; i++) {
                level.tickChunk(chunks.get(i), speed);
            }
            return;
        }

        String worldId = level.dimension().location().toString();
        long seed = level.getSeed();
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> worldStreams =
            TickParallelRuntime.RANDOM_STREAMS.computeIfAbsent(worldId,
                ignored -> new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<>());
        boolean raining = level.isRaining();
        boolean thundering = raining && level.isThundering();
        int thunderChance = thunderChanceOf(level);

        ChunkSample[] samples = new ChunkSample[count];
        FluidState emptyFluid = net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState();

        pool.parallelFor(count, 32, (from, to) -> {
            for (int i = from; i < to; i++) {
                ChunkSample hit = sampleChunk(chunks.get(i), worldStreams, seed, worldId, speed,
                    raining, thundering, thunderChance, emptyFluid);
                if (hit != null) {
                    samples[i] = hit;
                }
            }
        });
        executeSampledRandomBatch(level, worldId, samples, count, pool, null);
    }

    private static void executeSampledRandomBatch(ServerLevel level, String worldId,
                                                  ChunkSample[] samples, int count, WorkerPool pool,
                                                  PrebuiltRandomDag prebuiltDag) {
        List<ChunkSample> parallelSamples = prebuiltDag != null
            ? prebuiltDag.parallelSamples : new ArrayList<>(Math.min(count, 64));
        List<ChunkSample> mainThreadSamples = null;

        for (int i = 0; i < count; i++) {
            ChunkSample s = samples[i];
            if (s == null) {
                continue;
            }
            if (s.thunderHit && level instanceof TickParallelRuntime.TickLevelBridge bridge) {
                bridge.prts$tickThunder(s.chunk);
            }
            if (s.precipHits != null) {
                for (int p = 0, pn = s.precipHits.size(); p < pn; p++) {
                    level.tickPrecipitation(s.precipHits.get(p));
                }
            }
            if (prebuiltDag == null && s.parallelHits != null && !s.parallelHits.isEmpty()) {
                parallelSamples.add(s);
            }
            if (s.mainThreadHits != null && !s.mainThreadHits.isEmpty()) {
                if (mainThreadSamples == null) {
                    mainThreadSamples = new ArrayList<>(16);
                }
                mainThreadSamples.add(s);
            }
        }

        long parallelHitsTotal = 0L;
        int pCount = parallelSamples.size();
        if (pCount > 0) {
            if (pCount < MIN_DAG_PARALLEL_CHUNKS || !pool.accepting() || pool.count() <= 1) {
                for (int i = 0; i < pCount; i++) {
                    ChunkSample s = parallelSamples.get(i);
                    parallelHitsTotal += s.parallelHits.size();
                    executeSampleOnServerThread(level, s, true);
                }
            } else {
                long[] chunkKeys;
                int[] shardRadii;
                FlatDagScheduler.Graph graph;
                if (prebuiltDag != null) {
                    chunkKeys = prebuiltDag.chunkKeys;
                    shardRadii = prebuiltDag.shardRadii;
                    parallelHitsTotal = prebuiltDag.parallelHitsTotal;
                    graph = prebuiltDag.graph;
                } else {
                    chunkKeys = new long[pCount];
                    int[] weights = new int[pCount];
                    shardRadii = new int[pCount];
                    for (int i = 0; i < pCount; i++) {
                        ChunkSample s = parallelSamples.get(i);
                        ChunkPos cp = s.chunk.getPos();
                        chunkKeys[i] = cp.toLong();
                        int hits = s.parallelHits.size();
                        weights[i] = hits;
                        parallelHitsTotal += hits;
                        shardRadii[i] = computeRandomChunkWriteRadius(s.parallelHits);
                    }
                    graph = FlatDagScheduler.Graph.buildHeterogeneousChunkNeighborhood(chunkKeys, weights, shardRadii);
                }
                TickParallelRuntime.Scope[] scopes = new TickParallelRuntime.Scope[pCount];
                Throwable[] failures = new Throwable[pCount];
                for (int i = 0; i < pCount; i++) {
                    ChunkPos cp = parallelSamples.get(i).chunk.getPos();
                    scopes[i] = new TickParallelRuntime.Scope(
                        level, SharedBlockMutex.Owner.RANDOM_TICK, cp.x, cp.z, shardRadii[i], null, null);
                }
                List<ChunkSample> overlappedHostSamples = null;
                if (mainThreadSamples != null && !mainThreadSamples.isEmpty() && !KernelSettings.modParallel()) {
                    it.unimi.dsi.fastutil.longs.LongOpenHashSet parSet =
                        new it.unimi.dsi.fastutil.longs.LongOpenHashSet(pCount * 2);
                    for (int i = 0; i < pCount; i++) {
                        parSet.add(chunkKeys[i]);
                    }
                    List<ChunkSample> remainingHost = null;
                    for (int i = 0, mn = mainThreadSamples.size(); i < mn; i++) {
                        ChunkSample hs = mainThreadSamples.get(i);
                        if (!chunkTouchesWithinTwo(hs.chunk.getPos(), parSet)) {
                            if (overlappedHostSamples == null) {
                                overlappedHostSamples = new ArrayList<>(8);
                            }
                            overlappedHostSamples.add(hs);
                        } else {
                            if (remainingHost == null) {
                                remainingHost = new ArrayList<>(8);
                            }
                            remainingHost.add(hs);
                        }
                    }
                    mainThreadSamples = remainingHost;
                }
                FlatDagScheduler.Execution exec = FlatDagScheduler.launchAsync(
                    pool,
                    graph,
                    idx -> runRandomChunkOnWorker(level, worldId, parallelSamples.get(idx),
                        scopes[idx], failures, idx),
                    null,
                    Math.max(1, pool.count()),
                    null);
                if (overlappedHostSamples != null) {
                    final List<ChunkSample> hostOverlap = overlappedHostSamples;
                    MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                        for (int i = 0, n = hostOverlap.size(); i < n; i++) {
                            executeSampleOnServerThread(level, hostOverlap.get(i), false);
                        }
                        return null;
                    });
                }
                exec.await(true, true);
                for (int i = 0; i < pCount; i++) {
                    scopes[i].flushOnServerThread();
                }
                for (int i = 0; i < pCount; i++) {
                    if (failures[i] != null) {
                        TickParallelRuntime.rethrow(failures[i]);
                    }
                }
            }
        }

        if (mainThreadSamples != null) {
            final List<ChunkSample> hostSamples = mainThreadSamples;
            if (KernelSettings.modParallel()) {
                dispatchRandomMainOrModWave(level, hostSamples);
            } else {
                MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                    for (int i = 0, n = hostSamples.size(); i < n; i++) {
                        executeSampleOnServerThread(level, hostSamples.get(i), false);
                    }
                    return null;
                });
            }
        }

        RANDOM_BATCHES_PARALLEL.incrementAndGet();
        RANDOM_HITS_PARALLEL.addAndGet(parallelHitsTotal);
    }

    private static int computeRandomChunkWriteRadius(List<RandomHit> hits) {
        for (int i = 0, n = hits.size(); i < n; i++) {
            RandomHit h = hits.get(i);
            if (h.fluidTick() || h.crossChunk()) {
                return 1;
            }
            int lx = h.x() & 15;
            int lz = h.z() & 15;
            if (lx < 2 || lx > 13 || lz < 2 || lz > 13) {
                return 1;
            }
        }
        return 0;
    }

    private static boolean isStrictlySingleChunkRandomBlock(Block b) {
        return b instanceof CropBlock
            || b instanceof SugarCaneBlock
            || b instanceof CactusBlock
            || b instanceof NetherWartBlock
            || b instanceof SweetBerryBushBlock
            || b instanceof KelpBlock;
    }

    private static boolean chunkTouchesWithinTwo(ChunkPos cp,
                                                 it.unimi.dsi.fastutil.longs.LongOpenHashSet set) {
        int cx = cp.x;
        int cz = cp.z;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (set.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static ChunkSample sampleChunk(
            LevelChunk chunk,
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream> streams,
            long seed, String worldId, int speed, boolean raining,
            boolean thundering, int thunderChance, FluidState emptyFluid) {
        ChunkPos cp = chunk.getPos();
        long chunkKey = cp.toLong();
        SharedStream rng = streams.get(chunkKey);
        if (rng == null) {
            if (streams.size() > 32_768) {
                var fresh = new io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap<SharedStream>();
                TickParallelRuntime.RANDOM_STREAMS.replace(worldId, streams, fresh);
                streams = fresh;
            }
            rng = streams.computeIfAbsent(chunkKey,
                () -> new SharedStream(StreamKey.of(seed, worldId, worldId, "random_tick", chunkKey)));
        }
        int minX = cp.getMinBlockX();
        int minZ = cp.getMinBlockZ();
        ChunkSample sample = null;

        if (thundering && thunderChance > 0 && rng.nextInt(thunderChance) == 0) {
            sample = new ChunkSample(chunk);
            sample.thunderHit = true;
        }
        if (raining) {
            for (int i = 0; i < speed; i++) {
                if (rng.nextInt(48) == 0) {
                    int packed = rng.nextInt();
                    int rx = minX + (packed & 15);
                    int rz = minZ + ((packed >> 8) & 15);
                    if (sample == null) {
                        sample = new ChunkSample(chunk);
                    }
                    if (sample.precipHits == null) {
                        sample.precipHits = new ArrayList<>(2);
                    }
                    sample.precipHits.add(new BlockPos(rx, 0, rz));
                }
            }
        }

        LevelChunkSection[] sections = chunk.getSections();
        for (int secIdx = 0; secIdx < sections.length; secIdx++) {
            LevelChunkSection section = sections[secIdx];
            if (section == null || !section.isRandomlyTicking()) {
                continue;
            }
            boolean secBlocks = section.isRandomlyTickingBlocks();
            boolean secFluids = section.isRandomlyTickingFluids();
            if (!secBlocks && !secFluids) {
                continue;
            }
            int minY = chunk.getSectionYFromSectionIndex(secIdx) << 4;
            for (int i = 0; i < speed; i++) {
                int packed = rng.nextInt();
                int lx = packed & 15;
                int lz = (packed >> 8) & 15;
                int ly = (packed >> 16) & 15;
                BlockState state = section.getBlockState(lx, ly, lz);
                if (state.isAir()) {
                    continue;
                }
                boolean blockRand = secBlocks && state.isRandomlyTicking();
                boolean fluidRand = false;
                if (secFluids) {
                    FluidState fs = state.getFluidState();
                    fluidRand = fs != emptyFluid && fs.isRandomlyTicking();
                }
                if (!blockRand && !fluidRand) {
                    continue;
                }
                boolean mainOnly = isMainThreadRandomBlock(state);
                boolean crossChunk = fluidRand || !isStrictlySingleChunkRandomBlock(state.getBlock());
                RandomHit hit = new RandomHit(minX + lx, minY + ly, minZ + lz, blockRand, fluidRand,
                    mainOnly, crossChunk);
                if (sample == null) {
                    sample = new ChunkSample(chunk);
                }
                if (mainOnly) {
                    if (sample.mainThreadHits == null) {
                        sample.mainThreadHits = new ArrayList<>(2);
                    }
                    sample.mainThreadHits.add(hit);
                } else {
                    if (sample.parallelHits == null) {
                        sample.parallelHits = new ArrayList<>(4);
                    }
                    sample.parallelHits.add(hit);
                }
            }
        }
        return sample;
    }

    private static boolean isMainThreadRandomBlock(BlockState state) {
        if (state.hasBlockEntity()) {
            return true;
        }
        Block b = state.getBlock();
        if (!TickParallelRuntime.isVanillaTickType(b)) {
            return true;
        }
        return b instanceof SaplingBlock || b instanceof MushroomBlock
            || b instanceof FungusBlock || b instanceof BambooStalkBlock;
    }

    private static void runRandomChunkOnWorker(ServerLevel level, String worldId, ChunkSample sample,
                                               TickParallelRuntime.Scope scope, Throwable[] failures, int index) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        TickParallelRuntime.Scope priorScope = TickParallelRuntime.bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        boolean enteredPermit = !OwnerUnitPermit.authorized();
        boolean enteredBody = !OwnerBodyMarker.active();
        if (enteredPermit) {
            OwnerUnitPermit.enter(worldId);
            OwnerUnitPermit.bindLease("random-chunk:" + sample.chunk.getPos().toLong());
        }
        if (enteredBody) {
            OwnerBodyMarker.enter();
        }
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        OwnerRandomContext.enter(level, "random_tick", sample.chunk.getPos().toLong());
        try {
            executeHits(level, sample.parallelHits);
        } catch (OwnerReadDemand.ColdChunkPendingSignal ignored) {
            // Cold chunk read deferred without blocking host.
        } catch (Throwable thrown) {
            if (OwnerReadDemand.unwrapColdChunkPending(thrown) == null) {
                failures[index] = thrown;
            }
        } finally {
            OwnerRandomContext.exit();
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
                wt.clearChunkCache();
            }
            if (enteredBody) {
                OwnerBodyMarker.exit();
            }
            if (enteredPermit) {
                OwnerUnitPermit.exit();
            }
            TickParallelRuntime.unbind(priorScope);
        }
    }

    private static void dispatchRandomMainOrModWave(ServerLevel level, List<ChunkSample> samples) {
        String worldId = level.dimension().location().toString();
        List<ModTopologyWaveRuntime.WorkUnit> modUnits = null;
        List<RandomHit> l0Hits = null;
        for (int i = 0, n = samples.size(); i < n; i++) {
            List<RandomHit> hits = samples.get(i).mainThreadHits;
            if (hits == null) {
                continue;
            }
            for (int j = 0, m = hits.size(); j < m; j++) {
                RandomHit hit = hits.get(j);
                BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
                BlockState state = level.getBlockState(pos);
                Block block = state.getBlock();
                if (!state.hasBlockEntity() && !TickParallelRuntime.isVanillaTickType(block) && hit.blockTick() && !hit.fluidTick()) {
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        block, worldId, pos, Long.MIN_VALUE, ModDomain.Kind.RANDOM_TICK);
                    if (res.tier().allowsParallelWave()) {
                        if (modUnits == null) {
                            modUnits = new ArrayList<>(8);
                        }
                        long[] seed = new long[]{ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)};
                        modUnits.add(new ModTopologyWaveRuntime.WorkUnit(
                            worldId, res.laneGroupId(), ModDomain.Kind.RANDOM_TICK, res.tier(),
                            res.topologyKey(), res.processMutexKey(), seed, res.footprintRadius(),
                            () -> executeSingleRandomHit(level, hit)));
                        continue;
                    }
                }
                if (l0Hits == null) {
                    l0Hits = new ArrayList<>(4);
                }
                l0Hits.add(hit);
            }
        }
        if (modUnits != null && !modUnits.isEmpty()) {
            ModTopologyWaveRuntime.runWave(level, ModDomain.Kind.RANDOM_TICK, modUnits);
        }
        if (l0Hits != null && !l0Hits.isEmpty()) {
            final List<RandomHit> hostHits = l0Hits;
            MultiWorldTickRuntime.runOnHostWithLevel(level, () -> {
                executeHits(level, hostHits);
                return null;
            });
        }
    }

    private static void executeSingleRandomHit(ServerLevel level, RandomHit hit) {
        BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
        BlockState state = level.getBlockState(pos);
        net.minecraft.util.RandomSource rand = level.getRandom();
        if (hit.blockTick() && state.isRandomlyTicking()) {
            ArclightCaptures.captureTickingBlock(level, pos);
            try {
                state.randomTick(level, pos, rand);
            } finally {
                ArclightCaptures.resetTickingBlock();
            }
        }
    }

    private static void executeSampleOnServerThread(ServerLevel level, ChunkSample sample,
                                                    boolean parallelList) {
        List<RandomHit> hits = parallelList ? sample.parallelHits : sample.mainThreadHits;
        if (hits != null) {
            executeHits(level, hits);
        }
    }

    private static void executeHits(ServerLevel level, List<RandomHit> hits) {
        net.minecraft.util.RandomSource rand = level.getRandom();
        for (int i = 0, n = hits.size(); i < n; i++) {
            RandomHit hit = hits.get(i);
            BlockPos pos = new BlockPos(hit.x(), hit.y(), hit.z());
            BlockState state = level.getBlockState(pos);
            if (hit.blockTick() && state.isRandomlyTicking()) {
                ArclightCaptures.captureTickingBlock(level, pos);
                try {
                    state.randomTick(level, pos, rand);
                } finally {
                    ArclightCaptures.resetTickingBlock();
                }
            }
            if (hit.fluidTick()) {
                FluidState fluid = state.getFluidState();
                if (fluid.isRandomlyTicking()) {
                    fluid.randomTick(level, pos, rand);
                }
            }
        }
    }

    private static int thunderChanceOf(ServerLevel level) {
        try {
            if (level instanceof WorldBridge wb && wb.bridge$spigotConfig() != null) {
                return wb.bridge$spigotConfig().thunderChance;
            }
        } catch (Throwable ignored) {
        }
        return 100000;
    }

    static long randomBatchesParallel() {
        return RANDOM_BATCHES_PARALLEL.get();
    }

    static long randomHitsParallel() {
        return RANDOM_HITS_PARALLEL.get();
    }
}
