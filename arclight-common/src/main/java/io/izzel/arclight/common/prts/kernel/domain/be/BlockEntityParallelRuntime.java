/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.be;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WaveBarrier;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityAdmissionPolicy;
import io.izzel.arclight.common.prts.kernel.domain.dag.RegionTickDagRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerRandomContext;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import io.izzel.arclight.common.prts.kernel.domain.graph.IncrementalGraphEngine;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.AdaptiveFootprintRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModCircuitBreaker;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModDomain;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModIdentityResolver;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyRuleRegistry;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionBudgetScheduler;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopology;
import io.izzel.arclight.common.prts.kernel.domain.region.RegionTopologyWiring;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.support.PrtsPerfSampler;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/** Production parallel runtime for block entities and device transfer networks.
 * Maintains an incremental 6-neighbor {@link IncrementalGraphEngine} per world so connected
 * container/hopper/furnace chains stay in one deterministic ordered component while independent
 * machines execute concurrently on the shared {@link WorkerPool}. Unknown third-party mod block
 * entities explicitly remain on {@code COMPAT_MAIN}, and any fault demotes that class automatically. */
public final class BlockEntityParallelRuntime {

    /** Bridge implemented by LevelChunk's ticker wrappers to expose the backing BlockEntity and
     * zero-allocation wave metadata slots in O(1). */
    public interface TickerBridge {
        @Nullable
        BlockEntity prts$blockEntity();

        long prts$lastExecutedSeq();

        void prts$setLastExecutedSeq(long seq);

        long prts$liveCompatSeq();

        void prts$setLiveCompatSeq(long seq);

        long prts$cachedWaveId();

        @Nullable
        Object prts$cachedResolvedEntry();

        void prts$setCachedWave(long waveId, @Nullable Object resolvedEntry);
    }

    /** Per-tick chunk ticking-status cache implemented on {@code LevelChunk} for fast BE shells. */
    public interface ChunkTickingCache {
        boolean prts$isBlockTickingFast(BlockPos pos);

        default boolean prts$isBoundBlockTickingFast(BlockPos pos, long knownGameTime) {
            return prts$isBlockTickingFast(pos);
        }

        void prts$invalidateTickingCache();
    }

    /** Captured vanilla spawner activation state checked in O(spawners) on steady-state fast path. */
    record TrackedSpawner(BlockPos pos, int range, boolean wasActive) {
    }

    /** Precomputed vanilla BE parallel partition plan reused across steady-state ticks. */
    static final class PreparedVanillaPlan {
        final List<Entry> entries;
        final boolean serialFallback;
        @Nullable
        final List<List<Entry>> components;
        @Nullable
        final LongOpenHashSet[] compChunks;
        @Nullable
        final LongOpenHashSet[] exclusiveChunks;
        @Nullable
        final LongOpenHashSet[] componentPositions;

        PreparedVanillaPlan(List<Entry> entries, boolean serialFallback,
                            @Nullable List<List<Entry>> components,
                            @Nullable LongOpenHashSet[] compChunks,
                            @Nullable LongOpenHashSet[] exclusiveChunks,
                            @Nullable LongOpenHashSet[] componentPositions) {
            this.entries = entries;
            this.serialFallback = serialFallback;
            this.components = components;
            this.compChunks = compChunks;
            this.exclusiveChunks = exclusiveChunks;
            this.componentPositions = componentPositions;
        }
    }

    /** Epoch-gated steady-state snapshot allowing runTickBlockEntities to bypass full O(N) list scan. */
    static final class SteadyStateSnapshot {
        static final int VERIFY_INTERVAL = 200;
        static final int MAX_ABSORBABLE_TICKING_DRIFT = 128;
        static final int MAX_TAIL_APPEND_DELTA = 64;
        static final int MAX_REMOVAL_TICKS_BEFORE_COMPACT = 20;

        int sourceListSize;
        long tickerListEpoch;
        long tickingRangeEpoch;
        final long rebindEpoch;
        long compatAddedEpoch;
        final long deviceMutationEpoch;
        final int ruleVersion;
        final long circuitVersion;
        final long adaptiveVersion;
        @Nullable
        final List<Entry> cachedParallelEntries;
        @Nullable
        final PreparedVanillaPlan cachedVanillaPlan;
        @Nullable
        final TrackedSpawner[] trackedSpawners;
        @Nullable
        final LongOpenHashSet vanillaBeChunks;
        final LongOpenHashSet allTrackedBeChunks;
        @Nullable
        List<TickingBlockEntity> savedDeltaNew;
        int steadyStreak;
        int removalTicksObserved;

        SteadyStateSnapshot(int sourceListSize, long tickerListEpoch, long tickingRangeEpoch,
                            long rebindEpoch, long compatAddedEpoch, long deviceMutationEpoch,
                            int ruleVersion, long circuitVersion,
                            long adaptiveVersion, @Nullable List<Entry> cachedParallelEntries,
                            @Nullable PreparedVanillaPlan cachedVanillaPlan,
                            @Nullable TrackedSpawner[] trackedSpawners,
                            @Nullable LongOpenHashSet vanillaBeChunks,
                            LongOpenHashSet allTrackedBeChunks,
                            @Nullable List<TickingBlockEntity> savedDeltaNew) {
            this.sourceListSize = sourceListSize;
            this.tickerListEpoch = tickerListEpoch;
            this.tickingRangeEpoch = tickingRangeEpoch;
            this.rebindEpoch = rebindEpoch;
            this.compatAddedEpoch = compatAddedEpoch;
            this.deviceMutationEpoch = deviceMutationEpoch;
            this.ruleVersion = ruleVersion;
            this.circuitVersion = circuitVersion;
            this.adaptiveVersion = adaptiveVersion;
            this.cachedParallelEntries = cachedParallelEntries;
            this.cachedVanillaPlan = cachedVanillaPlan;
            this.trackedSpawners = trackedSpawners;
            this.vanillaBeChunks = vanillaBeChunks;
            this.allTrackedBeChunks = allTrackedBeChunks;
            this.savedDeltaNew = savedDeltaNew;
        }
    }

    /** Admission tier for block entity classes. */
    public enum Tier {
        PARALLEL_LOCAL,
        PARALLEL_DEVICE,
        COMPAT_MAIN
    }

    /** One runnable parallel ticker entry with its captured BlockEntityIdentity generation. */
    public record Entry(TickingBlockEntity ticker, BlockEntity blockEntity, BlockPos pos,
                        long posLong, long expectedGeneration, long networkComponentId) {
    }

    /** Per-component execution scope bound on a kernel worker thread while ticking BEs. */
    public static final class Scope {
        final ServerLevel level;
        final long gameTime;
        final LongOpenHashSet exclusiveChunks;
        final LongOpenHashSet componentPositions;
        List<Runnable> deferredPostActions;
        LongOpenHashSet deferredComparatorKeys;
        List<BlockPos> deferredComparatorPositions;
        List<Block> deferredComparatorBlocks;

        Scope(ServerLevel level, LongOpenHashSet exclusiveChunks, LongOpenHashSet componentPositions) {
            this.level = level;
            this.gameTime = (level != null && level.getLevelData() != null) ? level.getGameTime() : -1L;
            this.exclusiveChunks = exclusiveChunks;
            this.componentPositions = componentPositions;
        }

        public long gameTime() {
            return this.gameTime;
        }

        public boolean exclusivelyOwnsChunk(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            return this.exclusiveChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }

        public boolean ownsDevicePosition(Level target, BlockPos pos) {
            if (target != this.level || pos == null) {
                return false;
            }
            long key = pos.asLong();
            if (this.componentPositions.contains(key)) {
                return true;
            }
            return this.exclusiveChunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        }

        public void deferPostAction(Runnable action) {
            if (this.deferredPostActions == null) {
                this.deferredPostActions = new ArrayList<>(4);
            }
            this.deferredPostActions.add(action);
        }

        /** Defers a comparator neighbor signal update, deduplicating repeated triggers at the same
         * position within the wave so the host thread notifies each position at most once. */
        public void deferComparatorUpdate(Level target, BlockPos pos, Block block) {
            if (target == null || pos == null) {
                return;
            }
            if (target != this.level) {
                BlockPos immutable = pos.immutable();
                deferPostAction(() -> target.updateNeighbourForOutputSignal(immutable, block));
                return;
            }
            if (this.deferredComparatorKeys == null) {
                this.deferredComparatorKeys = new LongOpenHashSet(8);
                this.deferredComparatorPositions = new ArrayList<>(8);
                this.deferredComparatorBlocks = new ArrayList<>(8);
            }
            if (this.deferredComparatorKeys.add(pos.asLong())) {
                this.deferredComparatorPositions.add(pos.immutable());
                this.deferredComparatorBlocks.add(block);
            }
        }

        boolean hasDeferredWork() {
            return (this.deferredPostActions != null && !this.deferredPostActions.isEmpty())
                || (this.deferredComparatorPositions != null && !this.deferredComparatorPositions.isEmpty());
        }

        void flushOnServerThread() {
            if (this.deferredPostActions != null) {
                for (int i = 0, n = this.deferredPostActions.size(); i < n; i++) {
                    this.deferredPostActions.get(i).run();
                }
                this.deferredPostActions.clear();
            }
            if (this.deferredComparatorPositions != null) {
                for (int i = 0, n = this.deferredComparatorPositions.size(); i < n; i++) {
                    this.level.updateNeighbourForOutputSignal(
                        this.deferredComparatorPositions.get(i),
                        this.deferredComparatorBlocks.get(i));
                }
                this.deferredComparatorPositions.clear();
                this.deferredComparatorBlocks.clear();
                this.deferredComparatorKeys.clear();
            }
        }
    }

    static final class ResolvedEntry {
        final byte kind; // 1 = inline, 2 = bounded, 3 = lane
        final long chunkKey;
        final ModTopologyWaveRuntime.WorkUnit unit;

        ResolvedEntry(byte kind, long chunkKey, ModTopologyWaveRuntime.WorkUnit unit) {
            this.kind = kind;
            this.chunkKey = chunkKey;
            this.unit = unit;
        }
    }

    private static final AtomicLong NEXT_CACHED_WAVE_ID = new AtomicLong(1L);

    static final class CachedModWave {
        static final int MAX_DELTA_STREAK = 60;

        final long waveId;
        final int liveCount;
        final TickingBlockEntity[] tickers;
        @Nullable
        final java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> fallbackResolvedCache;
        final ModTopologyWaveRuntime.PreparedWave boundedWave;
        final ModTopologyWaveRuntime.PreparedWave laneWave;
        final TickingBlockEntity[] overlapInlineTickers;
        final TickingBlockEntity[] laneOverlapInlineTickers;
        final TickingBlockEntity[] inlineTickers;
        final long compatAddedEpoch;
        final long compatStructureEpoch;
        final int ruleVersion;
        final long circuitVersion;
        final long adaptiveVersion;
        final long builtAtTick;
        final long lastMutationTick;
        int deltaStreak;
        boolean forceRebuild;

        CachedModWave(long waveId, int liveCount, TickingBlockEntity[] tickers,
                      @Nullable java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> fallbackResolvedCache,
                      ModTopologyWaveRuntime.PreparedWave boundedWave,
                      ModTopologyWaveRuntime.PreparedWave laneWave,
                      TickingBlockEntity[] overlapInlineTickers,
                      TickingBlockEntity[] laneOverlapInlineTickers,
                      TickingBlockEntity[] inlineTickers,
                      long compatAddedEpoch, long compatStructureEpoch,
                      int ruleVersion, long circuitVersion,
                      long adaptiveVersion, long builtAtTick, long lastMutationTick) {
            this.waveId = waveId;
            this.liveCount = liveCount;
            this.tickers = tickers;
            this.fallbackResolvedCache = fallbackResolvedCache;
            this.boundedWave = boundedWave;
            this.laneWave = laneWave;
            this.overlapInlineTickers = overlapInlineTickers;
            this.laneOverlapInlineTickers = laneOverlapInlineTickers;
            this.inlineTickers = inlineTickers;
            this.compatAddedEpoch = compatAddedEpoch;
            this.compatStructureEpoch = compatStructureEpoch;
            this.ruleVersion = ruleVersion;
            this.circuitVersion = circuitVersion;
            this.adaptiveVersion = adaptiveVersion;
            this.builtAtTick = builtAtTick;
            this.lastMutationTick = lastMutationTick;
        }

        boolean withinRefreshWindow(long gameTime) {
            long refreshWindow = (gameTime - this.lastMutationTick) < 200L ? 200L : 600L;
            return gameTime >= this.builtAtTick && (gameTime - this.builtAtTick) < refreshWindow;
        }

        boolean matches(List<TickingBlockEntity> live, int ruleVer,
                        long circuitVer, long adaptiveVer, long gameTime, long beWaveSeq) {
            return matchWithDelta(live, ruleVer, circuitVer, adaptiveVer, gameTime, beWaveSeq, false) != null;
        }

        @Nullable
        List<TickingBlockEntity> matchWithDelta(List<TickingBlockEntity> live, int ruleVer,
                                                long circuitVer, long adaptiveVer, long gameTime,
                                                long beWaveSeq, boolean allowDelta) {
            if (this.forceRebuild
                || this.ruleVersion != ruleVer
                || this.circuitVersion != circuitVer
                || this.adaptiveVersion != adaptiveVer) {
                return null;
            }
            if (!withinRefreshWindow(gameTime)) {
                return null;
            }
            int n = live.size();
            int maxDeltaNew = allowDelta ? Math.max(64, this.liveCount / 10) : 0;
            if (n > this.liveCount + maxDeltaNew
                || (n < this.liveCount && (this.liveCount - n) * 5 >= this.liveCount)) {
                return null;
            }
            java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> fallback = this.fallbackResolvedCache;
            int matchedCount = 0;
            int matchedFallback = 0;
            List<TickingBlockEntity> deltaNew = null;
            for (int i = 0; i < n; i++) {
                TickingBlockEntity ticker = live.get(i);
                if (ticker == null || ticker.isRemoved()) {
                    continue;
                }
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setLiveCompatSeq(beWaveSeq);
                    if (tb.prts$cachedWaveId() == this.waveId) {
                        matchedCount++;
                    } else if (allowDelta) {
                        if (deltaNew == null) {
                            deltaNew = new ArrayList<>(Math.min(maxDeltaNew, 16));
                        }
                        if (deltaNew.size() >= maxDeltaNew) {
                            return null;
                        }
                        deltaNew.add(ticker);
                    } else {
                        return null;
                    }
                } else if (fallback != null && fallback.containsKey(ticker)) {
                    matchedFallback++;
                    matchedCount++;
                } else if (allowDelta) {
                    if (deltaNew == null) {
                        deltaNew = new ArrayList<>(Math.min(maxDeltaNew, 16));
                    }
                    if (deltaNew.size() >= maxDeltaNew) {
                        return null;
                    }
                    deltaNew.add(ticker);
                } else {
                    return null;
                }
            }
            if (fallback != null && matchedFallback != fallback.size()) {
                return null;
            }
            if (matchedCount < this.liveCount && (this.liveCount - matchedCount) * 5 >= this.liveCount) {
                return null;
            }
            return deltaNew != null ? deltaNew : java.util.Collections.emptyList();
        }
    }

    /** Lock-free-read, zero-boxing primitive long-to-long generation counter table. */
    static final class LongGenerationTable {
        private static final long EMPTY = Long.MIN_VALUE;

        private static final class Table {
            final AtomicLongArray keys;
            final AtomicLongArray values;
            final int mask;
            final int threshold;

            Table(int capacity) {
                this.keys = new AtomicLongArray(capacity);
                this.values = new AtomicLongArray(capacity);
                for (int i = 0; i < capacity; i++) {
                    this.keys.setPlain(i, EMPTY);
                }
                this.mask = capacity - 1;
                this.threshold = Math.max(1, (int) (capacity * 0.65f));
            }
        }

        private volatile Table table = new Table(256);
        private final AtomicLong emptyKeyValue = new AtomicLong();
        private int size;

        long get(long key) {
            if (key == EMPTY) {
                return emptyKeyValue.get();
            }
            Table t = this.table;
            int mask = t.mask;
            int slot = (int) HashCommon.mix(key) & mask;
            while (true) {
                long k = t.keys.getAcquire(slot);
                if (k == key) {
                    return t.values.get(slot);
                }
                if (k == EMPTY) {
                    return 0L;
                }
                slot = (slot + 1) & mask;
            }
        }

        long increment(long key) {
            if (key == EMPTY) {
                return emptyKeyValue.incrementAndGet();
            }
            synchronized (this) {
                Table t = this.table;
                int mask = t.mask;
                int slot = (int) HashCommon.mix(key) & mask;
                while (true) {
                    long k = t.keys.getPlain(slot);
                    if (k == key) {
                        return t.values.incrementAndGet(slot);
                    }
                    if (k == EMPTY) {
                        if (size + 1 > t.threshold) {
                            t = grow(t);
                            mask = t.mask;
                            slot = (int) HashCommon.mix(key) & mask;
                            while (t.keys.getPlain(slot) != EMPTY) {
                                slot = (slot + 1) & mask;
                            }
                        }
                        t.values.set(slot, 1L);
                        t.keys.setRelease(slot, key);
                        size++;
                        return 1L;
                    }
                    slot = (slot + 1) & mask;
                }
            }
        }

        private Table grow(Table old) {
            Table grown = new Table(old.keys.length() << 1);
            int mask = grown.mask;
            for (int i = 0, len = old.keys.length(); i < len; i++) {
                long k = old.keys.getPlain(i);
                if (k == EMPTY) {
                    continue;
                }
                long v = old.values.get(i);
                int slot = (int) HashCommon.mix(k) & mask;
                while (grown.keys.getPlain(slot) != EMPTY) {
                    slot = (slot + 1) & mask;
                }
                grown.values.setPlain(slot, v);
                grown.keys.setPlain(slot, k);
            }
            this.table = grown;
            return grown;
        }
    }

    private static final LongOpenHashSet EMPTY_LONG_SET = new LongOpenHashSet(0);
    private static final Long2LongOpenHashMap EMPTY_COMPONENTS = createEmptyComponents();

    private static Long2LongOpenHashMap createEmptyComponents() {
        Long2LongOpenHashMap m = new Long2LongOpenHashMap(0);
        m.defaultReturnValue(Long.MIN_VALUE);
        return m;
    }

    static final class WorldGraphState {
        final String worldId;
        final IncrementalGraphEngine graph = new IncrementalGraphEngine();
        final LongGenerationTable generations = new LongGenerationTable();
        final LongOpenHashSet deviceNodes = new LongOpenHashSet(64);
        final LongOpenHashSet compatPositions = new LongOpenHashSet(64);
        final LongOpenHashSet dirtyCompatChunks = new LongOpenHashSet(16);
        volatile LongOpenHashSet deviceNodesSnapshot = EMPTY_LONG_SET;
        final AtomicLong mutationEpoch = new AtomicLong(1L);
        final AtomicLong deviceMutationEpoch = new AtomicLong(1L);
        final AtomicLong deviceAddEpoch = new AtomicLong(1L);
        final AtomicLong compatAddedEpoch = new AtomicLong(1L);
        final AtomicLong compatRemovedCount = new AtomicLong();
        final AtomicLong compatStructureEpoch = new AtomicLong(1L);
        final AtomicLong tickerListEpoch = new AtomicLong(1L);
        final AtomicLong worldRebindEpoch = new AtomicLong(1L);
        final ConcurrentHashMap<Long, AtomicLong> chunkGenCounters = new ConcurrentHashMap<>(256);
        final java.util.concurrent.atomic.AtomicBoolean tickerRemovalObserved =
            new java.util.concurrent.atomic.AtomicBoolean();
        private final AtomicLong nextBeWaveSeq = new AtomicLong(1L);
        volatile long activeBeWaveSeq;
        long lastComputedRevision = -1L;
        long ordinal;
        Long2LongOpenHashMap cachedComponents = EMPTY_COMPONENTS;
        volatile CachedModWave cachedModWave;
        volatile SteadyStateSnapshot steadySnapshot;
        long lastMutationTick = Long.MIN_VALUE;

        WorldGraphState(String worldId) {
            this.worldId = worldId;
        }

        long beginOrGetBeWaveSeq() {
            long seq = this.activeBeWaveSeq;
            if (seq == 0L) {
                seq = this.nextBeWaveSeq.incrementAndGet();
                this.activeBeWaveSeq = seq;
            }
            return seq;
        }

        void finishBeWaveSeq() {
            this.activeBeWaveSeq = 0L;
        }

        AtomicLong chunkGenerationCounter(long chunkKey) {
            return chunkGenCounters.computeIfAbsent(chunkKey, ignored -> new AtomicLong(1L));
        }

        long bumpGeneration(long posLong) {
            long next = generations.increment(posLong);
            mutationEpoch.incrementAndGet();
            long ck = ChunkPos.asLong(BlockPos.getX(posLong) >> 4, BlockPos.getZ(posLong) >> 4);
            AtomicLong chunkCounter = chunkGenCounters.get(ck);
            if (chunkCounter != null) {
                chunkCounter.incrementAndGet();
            }
            return next;
        }

        void trackCompatAdded(long posLong) {
            trackCompatAdded(posLong, true);
        }

        void trackCompatAdded(long posLong, boolean bumpAddedEpoch) {
            synchronized (compatPositions) {
                compatPositions.add(posLong);
            }
            if (bumpAddedEpoch) {
                compatAddedEpoch.incrementAndGet();
            }
            compatStructureEpoch.incrementAndGet();
        }

        void trackCompatRemoved(long posLong) {
            boolean removed;
            synchronized (compatPositions) {
                removed = compatPositions.remove(posLong);
            }
            if (removed) {
                compatRemovedCount.incrementAndGet();
                compatStructureEpoch.incrementAndGet();
            }
        }

        void trackCompatRemovedBatch(Collection<BlockPos> positions) {
            int removedCount = 0;
            synchronized (compatPositions) {
                if (!compatPositions.isEmpty()) {
                    for (BlockPos pos : positions) {
                        if (compatPositions.remove(pos.asLong())) {
                            removedCount++;
                        }
                    }
                }
            }
            if (removedCount > 0) {
                compatRemovedCount.addAndGet(removedCount);
                compatStructureEpoch.incrementAndGet();
            }
        }

        void markCompatChunkDirty(long chunkKey) {
            synchronized (dirtyCompatChunks) {
                dirtyCompatChunks.add(chunkKey);
            }
        }

        void markCompatChunksDirty(Collection<BlockPos> positions) {
            synchronized (dirtyCompatChunks) {
                for (BlockPos pos : positions) {
                    dirtyCompatChunks.add(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
                }
            }
        }

        @Nullable
        LongOpenHashSet drainDirtyCompatChunks() {
            synchronized (dirtyCompatChunks) {
                if (dirtyCompatChunks.isEmpty()) {
                    return null;
                }
                LongOpenHashSet copy = new LongOpenHashSet(dirtyCompatChunks);
                dirtyCompatChunks.clear();
                return copy;
            }
        }

        long currentGeneration(long posLong) {
            return generations.get(posLong);
        }

        boolean containsDeviceNode(long posLong) {
            LongOpenHashSet snap = deviceNodesSnapshot;
            return !snap.isEmpty() && snap.contains(posLong);
        }

        boolean hasAdjacentDeviceNode(BlockPos pos) {
            LongOpenHashSet snap = deviceNodesSnapshot;
            if (snap.isEmpty() || pos == null) {
                return false;
            }
            int x = pos.getX();
            int y = pos.getY();
            int z = pos.getZ();
            return snap.contains(BlockPos.asLong(x + 1, y, z))
                || snap.contains(BlockPos.asLong(x - 1, y, z))
                || snap.contains(BlockPos.asLong(x, y + 1, z))
                || snap.contains(BlockPos.asLong(x, y - 1, z))
                || snap.contains(BlockPos.asLong(x, y, z + 1))
                || snap.contains(BlockPos.asLong(x, y, z - 1));
        }

        void addDeviceNode(BlockPos pos) {
            addDeviceNode(pos, true);
        }

        void addDeviceNode(BlockPos pos, boolean bumpAddEpoch) {
            long posLong = pos.asLong();
            synchronized (deviceNodes) {
                if (!deviceNodes.add(posLong)) {
                    return;
                }
                mutationEpoch.incrementAndGet();
                deviceMutationEpoch.incrementAndGet();
                if (bumpAddEpoch) {
                    deviceAddEpoch.incrementAndGet();
                }
                graph.addNode(posLong);
                for (Direction dir : Direction.values()) {
                    long neighbor = pos.relative(dir).asLong();
                    if (deviceNodes.contains(neighbor)) {
                        graph.addEdge(posLong, neighbor, 1L);
                    }
                }
                deviceNodesSnapshot = new LongOpenHashSet(deviceNodes);
            }
        }

        void removeDeviceNode(long posLong) {
            synchronized (deviceNodes) {
                if (deviceNodes.remove(posLong)) {
                    mutationEpoch.incrementAndGet();
                    deviceMutationEpoch.incrementAndGet();
                    graph.removeNode(posLong);
                    deviceNodesSnapshot = deviceNodes.isEmpty() ? EMPTY_LONG_SET : new LongOpenHashSet(deviceNodes);
                }
            }
        }

        void removeDeviceNodesBatch(Collection<BlockPos> positions) {
            synchronized (deviceNodes) {
                if (deviceNodes.isEmpty()) {
                    return;
                }
                boolean removedAny = false;
                for (BlockPos pos : positions) {
                    if (pos == null) {
                        continue;
                    }
                    long posLong = pos.asLong();
                    if (deviceNodes.remove(posLong)) {
                        graph.removeNode(posLong);
                        removedAny = true;
                    }
                }
                if (removedAny) {
                    mutationEpoch.incrementAndGet();
                    deviceMutationEpoch.incrementAndGet();
                    deviceNodesSnapshot = deviceNodes.isEmpty() ? EMPTY_LONG_SET : new LongOpenHashSet(deviceNodes);
                }
            }
        }

        Long2LongOpenHashMap components() {
            synchronized (deviceNodes) {
                long rev = graph.topologyRevision();
                if (rev == lastComputedRevision) {
                    return cachedComponents;
                }
                if (deviceNodes.isEmpty()) {
                    cachedComponents = EMPTY_COMPONENTS;
                    lastComputedRevision = rev;
                    return cachedComponents;
                }
                IncrementalGraphEngine.Identity id = graph.identity(
                    IncrementalGraphEngine.GraphKind.DEVICE_TRANSFER_NETWORK,
                    worldId, 1L, "devices", ++ordinal);
                long budget = Math.max(256L, deviceNodes.size() + 64L);
                Long2LongOpenHashMap res = graph.incrementalPrimitiveComponents(id, budget);
                if (res != null) {
                    cachedComponents = res;
                    lastComputedRevision = rev;
                }
                return cachedComponents;
            }
        }
    }

    private static final int MIN_PARALLEL_BES = 8;
    private static final int MIN_MOD_LANE_WAVE_UNITS = 16;
    private static final AtomicLong GLOBAL_REBIND_EPOCH = new AtomicLong(1L);
    private static final AtomicLong STEADY_ZERO_SCAN_HITS = new AtomicLong();
    private static final AtomicLong STEADY_MISS_NO_SNAPSHOT = new AtomicLong();
    private static final AtomicLong STEADY_MISS_REMOVAL_CAP = new AtomicLong();
    private static final AtomicLong STEADY_MISS_WINDOW = new AtomicLong();
    private static final AtomicLong STEADY_MISS_TICKING_DRIFT = new AtomicLong();
    private static final AtomicLong STEADY_MISS_REBIND = new AtomicLong();
    private static final AtomicLong STEADY_MISS_DEVICE = new AtomicLong();
    private static final AtomicLong STEADY_MISS_TICKER_EPOCH = new AtomicLong();
    private static final AtomicLong STEADY_MISS_VERSION = new AtomicLong();
    private static final AtomicLong STEADY_MISS_TAIL_DELTA = new AtomicLong();
    private static final AtomicLong STEADY_MISS_SPAWNER = new AtomicLong();

    /** Records a new ticker registration in Level.addBlockEntityTicker to invalidate steady-state scan skip. */
    public static void notifyTickerAdded(ServerLevel level) {
        if (level != null) {
            worldState(level).tickerListEpoch.incrementAndGet();
        }
    }

    /** Records a pure removal rebind (to NULL_TICKER) without invalidating steady-state rebind epochs. */
    public static void notifyTickerRemoved(ServerLevel level) {
        if (level != null) {
            worldState(level).tickerRemovalObserved.set(true);
        }
    }

    /** Records an in-place RebindableTickingBlockEntityWrapper.rebind() scoped to one world. */
    public static void notifyTickerRebound(ServerLevel level) {
        if (level != null) {
            worldState(level).worldRebindEpoch.incrementAndGet();
        } else {
            GLOBAL_REBIND_EPOCH.incrementAndGet();
        }
    }

    /** Records an in-place RebindableTickingBlockEntityWrapper.rebind() to invalidate steady-state scan skip. */
    public static void notifyGlobalTickerRebound() {
        GLOBAL_REBIND_EPOCH.incrementAndGet();
    }

    private static long combinedRebindEpoch(WorldGraphState state) {
        return GLOBAL_REBIND_EPOCH.get() + state.worldRebindEpoch.get();
    }

    /** Returns the monotonic global rebind epoch for diagnostics and regression tests. */
    public static long globalRebindEpoch() {
        return GLOBAL_REBIND_EPOCH.get();
    }

    /** Returns the cumulative steady-state zero-scan fast-path hit count. */
    public static long steadyZeroScanHits() {
        return STEADY_ZERO_SCAN_HITS.get();
    }

    /** Formats a concise steady-state BE fast-path diagnostic line, or null when no samples exist. */
    @Nullable
    public static String steadyStateDiagnosticLine() {
        long hits = STEADY_ZERO_SCAN_HITS.get();
        long mNoSnap = STEADY_MISS_NO_SNAPSHOT.get();
        long mRem = STEADY_MISS_REMOVAL_CAP.get();
        long mWin = STEADY_MISS_WINDOW.get();
        long mDrift = STEADY_MISS_TICKING_DRIFT.get();
        long mReb = STEADY_MISS_REBIND.get();
        long mDev = STEADY_MISS_DEVICE.get();
        long mTkr = STEADY_MISS_TICKER_EPOCH.get();
        long mVer = STEADY_MISS_VERSION.get();
        long mTail = STEADY_MISS_TAIL_DELTA.get();
        long mSpawn = STEADY_MISS_SPAWNER.get();
        long misses = mNoSnap + mRem + mWin + mDrift + mReb + mDev + mTkr + mVer + mTail + mSpawn;
        long total = hits + misses;
        if (total <= 0L) {
            return null;
        }
        double pct = (100.0d * hits) / total;
        String color = pct >= 75.0d ? "§a" : (pct >= 40.0d ? "§e" : "§c");
        return String.format(java.util.Locale.ROOT,
            "§b[PRTS]§r §7BE SteadyState: %s%.1f%% hit §7(%d/%d | miss: snap=%d rem=%d win=%d drift=%d reb=%d dev=%d tkr=%d ver=%d tail=%d spawner=%d)",
            color, pct, hits, total, mNoSnap, mRem, mWin, mDrift, mReb, mDev, mTkr, mVer, mTail, mSpawn);
    }

    /** Resets steady-state hit/miss diagnostic counters (intended for tests). */
    public static void resetSteadyStateStatsForTests() {
        STEADY_ZERO_SCAN_HITS.set(0L);
        STEADY_MISS_NO_SNAPSHOT.set(0L);
        STEADY_MISS_REMOVAL_CAP.set(0L);
        STEADY_MISS_WINDOW.set(0L);
        STEADY_MISS_TICKING_DRIFT.set(0L);
        STEADY_MISS_REBIND.set(0L);
        STEADY_MISS_DEVICE.set(0L);
        STEADY_MISS_TICKER_EPOCH.set(0L);
        STEADY_MISS_VERSION.set(0L);
        STEADY_MISS_TAIL_DELTA.set(0L);
        STEADY_MISS_SPAWNER.set(0L);
    }

    private static long currentTickingRangeEpoch(ServerLevel level) {
        if (level == null) {
            return -1L;
        }
        var cs = level.getChunkSource();
        if (cs == null || cs.chunkMap == null) {
            return -1L;
        }
        var dm = cs.chunkMap.getDistanceManager();
        return (Object) dm instanceof OwnerReadDemand.TickingRangeEpochBridge bridge
            ? bridge.prts$tickingRangeEpoch() : -1L;
    }

    private static boolean copyChangedTickingChunksSince(ServerLevel level, long sinceEpoch,
                                                         LongOpenHashSet out) {
        if (level == null) {
            return false;
        }
        var cs = level.getChunkSource();
        if (cs == null || cs.chunkMap == null) {
            return false;
        }
        var dm = cs.chunkMap.getDistanceManager();
        return (Object) dm instanceof OwnerReadDemand.TickingRangeEpochBridge bridge
            && bridge.prts$copyChangedTickingChunksSince(sinceEpoch, out);
    }

    /** Absorbs a ticking-range epoch bump into {@code steady} only when <=32 chunks crossed <33
     * and NONE of those chunks contain any tracked BE (active or dormant). */
    static boolean tryAbsorbNonBeTickingRangeDrift(
            OwnerReadDemand.TickingRangeEpochBridge bridge, SteadyStateSnapshot steady,
            long currentEpoch) {
        if (bridge == null || steady == null || currentEpoch == steady.tickingRangeEpoch) {
            return currentEpoch >= 0L && steady != null && currentEpoch == steady.tickingRangeEpoch;
        }
        LongOpenHashSet changed = new LongOpenHashSet(16);
        if (!bridge.prts$copyChangedTickingChunksSince(steady.tickingRangeEpoch, changed)
                || changed.size() > SteadyStateSnapshot.MAX_ABSORBABLE_TICKING_DRIFT) {
            return false;
        }
        LongOpenHashSet tracked = steady.allTrackedBeChunks;
        if (tracked != null && !tracked.isEmpty()) {
            var it = changed.iterator();
            while (it.hasNext()) {
                if (tracked.contains(it.nextLong())) {
                    return false;
                }
            }
        }
        steady.tickingRangeEpoch = currentEpoch;
        return true;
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

    private static final ClassValue<Tier> TIER_CACHE = new ClassValue<>() {
        @Override
        protected Tier computeValue(Class<?> type) {
            if (type == HopperBlockEntity.class || type == CrafterBlockEntity.class) {
                return Tier.PARALLEL_DEVICE;
            }
            if (type == AbstractFurnaceBlockEntity.class
                || AbstractFurnaceBlockEntity.class.isAssignableFrom(type)
                || type == BrewingStandBlockEntity.class
                || type == CampfireBlockEntity.class
                || type == EnchantingTableBlockEntity.class
                || type == BeaconBlockEntity.class
                || type == BellBlockEntity.class
                || type == TheEndGatewayBlockEntity.class
                || type == DaylightDetectorBlockEntity.class
                || type == ConduitBlockEntity.class
                || SignBlockEntity.class.isAssignableFrom(type)) {
                // Only admit vanilla Minecraft classes by default; mod subclasses stay COMPAT_MAIN.
                String pkg = type.getPackageName();
                if (pkg.startsWith("net.minecraft.")) {
                    return Tier.PARALLEL_LOCAL;
                }
            }
            return Tier.COMPAT_MAIN;
        }
    };

    private static final String NEOFORGE_BLOCK_EXT_CLASS =
        "net.neoforged.neoforge.common.extensions.IBlockExtension";

    private static final ClassValue<Integer> OUTPUT_SIGNAL_BLOCK_FLAGS = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            int flags = 0;
            boolean foundExtMethod = false;
            try {
                java.lang.reflect.Method onChange = type.getMethod("onNeighborChange",
                    BlockState.class, net.minecraft.world.level.LevelReader.class, BlockPos.class, BlockPos.class);
                foundExtMethod = true;
                if (!NEOFORGE_BLOCK_EXT_CLASS.equals(onChange.getDeclaringClass().getName())) {
                    flags |= 1;
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
                flags |= 1;
            }
            try {
                java.lang.reflect.Method weakChanges = type.getMethod("getWeakChanges",
                    BlockState.class, net.minecraft.world.level.LevelReader.class, BlockPos.class);
                foundExtMethod = true;
                if (!NEOFORGE_BLOCK_EXT_CLASS.equals(weakChanges.getDeclaringClass().getName())) {
                    flags |= 2;
                }
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
                flags |= 2;
            }
            if (!foundExtMethod && net.minecraft.world.level.block.ComparatorBlock.class.isAssignableFrom(type)) {
                flags |= 3;
            }
            return flags;
        }
    };

    /** Returns true if any loaded 1-block neighbor overrides onNeighborChange or any 2-block
     * neighbor behind a redstone conductor overrides getWeakChanges; returns false only when
     * Level.updateNeighbourForOutputSignal is provably a no-op so workers skip host deferral. */
    public static boolean hasOutputSignalListener(@Nullable Level level, @Nullable BlockPos pos) {
        if (pos == null || !(level instanceof ServerLevel serverLevel)) {
            return true;
        }
        var chunkSource = serverLevel.getChunkSource();
        if (chunkSource == null) {
            return true;
        }
        int bx = pos.getX();
        int by = pos.getY();
        int bz = pos.getZ();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        try {
            for (Direction dir : Direction.values()) {
                int nx = bx + dir.getStepX();
                int ny = by + dir.getStepY();
                int nz = bz + dir.getStepZ();
                LevelChunk c1 = chunkSource.getChunkNow(nx >> 4, nz >> 4);
                if (c1 == null) {
                    continue;
                }
                cursor.set(nx, ny, nz);
                BlockState s1 = c1.getBlockState(cursor);
                if ((OUTPUT_SIGNAL_BLOCK_FLAGS.get(s1.getBlock().getClass()) & 1) != 0) {
                    return true;
                }
                if (s1.isRedstoneConductor(level, cursor)) {
                    int n2x = nx + dir.getStepX();
                    int n2y = ny + dir.getStepY();
                    int n2z = nz + dir.getStepZ();
                    LevelChunk c2 = (n2x >> 4) == (nx >> 4) && (n2z >> 4) == (nz >> 4)
                        ? c1 : chunkSource.getChunkNow(n2x >> 4, n2z >> 4);
                    if (c2 == null) {
                        continue;
                    }
                    cursor.set(n2x, n2y, n2z);
                    BlockState s2 = c2.getBlockState(cursor);
                    if ((OUTPUT_SIGNAL_BLOCK_FLAGS.get(s2.getBlock().getClass()) & 2) != 0) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static final class NonSevereBeFaultStreak {
        long windowStartTick = Long.MIN_VALUE;
        int count;
    }

    private static final Set<Class<?>> DEMOTED_CLASSES = ConcurrentHashMap.newKeySet();
    private static final ConcurrentHashMap<Class<?>, NonSevereBeFaultStreak> NON_SEVERE_BE_FAULTS =
        new ConcurrentHashMap<>();
    private static volatile java.util.function.Predicate<net.minecraft.world.level.block.Block> moddedBlockItemHandlerProbe;

    /** Installs the NeoForge BlockCapability ItemHandler provider probe without coupling common to NeoForge. */
    public static void installModdedBlockItemHandlerProbe(
            @Nullable java.util.function.Predicate<net.minecraft.world.level.block.Block> probe) {
        moddedBlockItemHandlerProbe = probe;
    }
    private static final ConcurrentHashMap<String, WorldGraphState> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicInteger NON_WORKER_SCOPES = new AtomicInteger();
    private static final ThreadLocal<Scope> FALLBACK_SCOPE = new ThreadLocal<>();

    private static final class ClassifyCache {
        final long[] keys = new long[2048];
        final int[] gens = new int[2048];
        final byte[] states = new byte[2048];
    }

    private static final class TickScratch {
        TickingBlockEntity[] snap = new TickingBlockEntity[512];
        byte[] flags = new byte[512];
        BlockEntity[] resolvedBes = new BlockEntity[512];

        void ensureCapacity(int n) {
            if (snap.length < n) {
                int cap = Math.max(n, snap.length << 1);
                snap = new TickingBlockEntity[cap];
                flags = new byte[cap];
                resolvedBes = new BlockEntity[cap];
            } else {
                Arrays.fill(flags, 0, n, (byte) 0);
            }
        }

        void clearRefs(int n) {
            Arrays.fill(snap, 0, n, null);
            Arrays.fill(resolvedBes, 0, n, null);
        }
    }

    private static final ThreadLocal<TickScratch> TICK_SCRATCH =
        ThreadLocal.withInitial(TickScratch::new);

    private static final class PartitionScratch {
        final Long2IntOpenHashMap netToFirst = new Long2IntOpenHashMap(256);
        final Long2IntOpenHashMap cellToFirst = new Long2IntOpenHashMap(256);
        int[] parent = new int[256];
        int[] rootToGroup = new int[256];

        PartitionScratch() {
            netToFirst.defaultReturnValue(-1);
            cellToFirst.defaultReturnValue(-1);
        }

        void prepare(int n) {
            netToFirst.clear();
            cellToFirst.clear();
            if (parent.length < n) {
                int next = Math.max(n, parent.length * 2);
                parent = new int[next];
                rootToGroup = new int[next];
            }
        }
    }

    private static final ThreadLocal<ClassifyCache> BE_CLASSIFY_CACHE =
        ThreadLocal.withInitial(ClassifyCache::new);
    private static final AtomicInteger BE_CLASSIFY_GEN = new AtomicInteger(1);
    private static final ThreadLocal<PartitionScratch> PARTITION_SCRATCH =
        ThreadLocal.withInitial(PartitionScratch::new);

    private static final AtomicLong PARALLEL_WAVES = new AtomicLong();
    private static final AtomicLong PARALLEL_COMPONENTS = new AtomicLong();
    private static final AtomicLong PARALLEL_BES_EXECUTED = new AtomicLong();
    private static final AtomicLong COMPAT_BES_EXECUTED = new AtomicLong();
    private static final AtomicLong STALE_IDENTITY_REFUSED = new AtomicLong();
    private static final AtomicLong CIRCUIT_BREAKER_DEMOTIONS = new AtomicLong();
    private static final AtomicLong INCREMENTAL_CACHE_REBUILDS = new AtomicLong();
    private static final AtomicLong INCREMENTAL_UNITS_REUSED = new AtomicLong();

    static {
        OwnerReadDemand.installCooperativeWaitHooks();
        EntityAdmissionPolicy.setQuarantineListener((type, cause) -> {
            String classKey = "cls:" + type.getName();
            ModCircuitBreaker.recordFailure(classKey, ModDomain.Kind.ENTITY, ModDomain.Tier.L1_LANE, cause);
        });
        io.izzel.arclight.common.prts.kernel.observe.KernelCommandExtension
            .registerModCompatSupplier(() -> {
                List<String> lines = new ArrayList<>(ModTopologyRuleRegistry.diagnosticLines());
                String steadyLine = steadyStateDiagnosticLine();
                if (steadyLine != null) {
                    lines.add(steadyLine);
                }
                return lines;
            });
    }

    private BlockEntityParallelRuntime() {
    }

    /** Evicts per-world device graph state when a dynamic world unloads. */
    public static void evictWorld(ServerLevel level) {
        if (level != null) {
            String worldId = level.dimension().location().toString();
            WORLDS.remove(worldId);
            AdaptiveFootprintRegistry.evictWorld(worldId);
            RegionTopologyWiring.evictWorld(worldId);
            RegionBudgetScheduler.evictWorld(worldId);
        }
    }

    /** Returns the active BE parallel scope on this thread, or null outside a parallel BE wave. */
    public static Scope current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (Scope) wt.beParallelScope;
        }
        if (NON_WORKER_SCOPES.get() == 0) {
            return null;
        }
        return FALLBACK_SCOPE.get();
    }

    /** Whether the calling thread is inside a G2 parallel BE wave. */
    public static boolean active() {
        return current() != null;
    }

    /** Classifies one block entity class into its execution tier. */
    public static Tier tierOf(Class<?> beClass) {
        if (beClass == null || DEMOTED_CLASSES.contains(beClass)) {
            return Tier.COMPAT_MAIN;
        }
        return TIER_CACHE.get(beClass);
    }

    private static boolean touchesModdedTransferNeighbor(ServerLevel level, BlockPos pos, BlockEntity be) {
        if (be instanceof HopperBlockEntity) {
            if (isModdedTransferTargetAt(level, pos.above())) {
                return true;
            }
            Direction facing = be.getBlockState().getOptionalValue(HopperBlock.FACING).orElse(Direction.DOWN);
            return isModdedTransferTargetAt(level, pos.relative(facing));
        }
        if (be instanceof CrafterBlockEntity) {
            FrontAndTop orientation = be.getBlockState().getOptionalValue(BlockStateProperties.ORIENTATION).orElse(null);
            return orientation != null && isModdedTransferTargetAt(level, pos.relative(orientation.front()));
        }
        return false;
    }

    static boolean isModdedTransferTargetAt(ServerLevel level, BlockPos targetPos) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(targetPos.getX() >> 4, targetPos.getZ() >> 4);
        if (chunk == null) {
            return true;
        }
        BlockEntity neighborBe = chunk.getBlockEntities().get(targetPos);
        if (neighborBe != null && !neighborBe.getClass().getName().startsWith("net.minecraft.")) {
            return true;
        }
        BlockState state = chunk.getBlockState(targetPos);
        if (state.isAir()) {
            return false;
        }
        net.minecraft.world.level.block.Block block = state.getBlock();
        if (block.getClass().getName().startsWith("net.minecraft.")) {
            return false;
        }
        if (block instanceof net.minecraft.world.WorldlyContainerHolder || state.hasBlockEntity()) {
            return true;
        }
        java.util.function.Predicate<net.minecraft.world.level.block.Block> probe = moddedBlockItemHandlerProbe;
        return probe != null && probe.test(block);
    }

    private static boolean hasAnyHopperBukkitListeners() {
        return io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasInventoryMoveItemListeners()
            || io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasInventoryPickupItemListeners()
            || io.izzel.arclight.common.mod.util.BukkitEventFastGate.hasHopperInventorySearchListeners();
    }

    /** Returns true for vanilla ticking BEs that can run directly inside PreLaunchedBeDag
     * when mod-parallel is enabled, eliminating gateVanillaBe stalls on mixed mod bases. */
    static boolean isModDagUnifiableVanillaBe(@Nullable BlockEntity be) {
        if (be == null) {
            return false;
        }
        Class<?> cls = be.getClass();
        if (!cls.getName().startsWith("net.minecraft.")) {
            return false;
        }
        if (cls == HopperBlockEntity.class) {
            return !hasAnyHopperBukkitListeners();
        }
        return cls == CrafterBlockEntity.class
            || be instanceof AbstractFurnaceBlockEntity
            || cls == BrewingStandBlockEntity.class
            || cls == CampfireBlockEntity.class
            || cls == DaylightDetectorBlockEntity.class;
    }

    static boolean shouldRouteToModDag(ServerLevel level, BlockPos pos, BlockEntity be,
                                       Tier tier, boolean unifyVanillaInModDag) {
        if (tier == Tier.COMPAT_MAIN) {
            return true;
        }
        if (unifyVanillaInModDag && isModDagUnifiableVanillaBe(be)) {
            return true;
        }
        return tier == Tier.PARALLEL_DEVICE && touchesModdedTransferNeighbor(level, pos, be);
    }

    /** Admits eligible vanilla BEs into L1_5_TOPOLOGY compat waves; hoppers additionally require
     * 0 Bukkit hopper listeners and no live ItemEntity sitting in their 1x2x1 pickup box. */
    static boolean canRunVanillaCompatBeInTopologyWave(@Nullable ServerLevel level,
                                                       @Nullable BlockPos pos,
                                                       @Nullable BlockEntity be) {
        if (be == null) {
            return false;
        }
        Class<?> cls = be.getClass();
        if (cls == CrafterBlockEntity.class) {
            return true;
        }
        if (cls.getName().startsWith("net.minecraft.")
                && (be instanceof AbstractFurnaceBlockEntity
                    || cls == BrewingStandBlockEntity.class
                    || cls == CampfireBlockEntity.class
                    || cls == DaylightDetectorBlockEntity.class)) {
            return true;
        }
        if (cls != HopperBlockEntity.class) {
            return false;
        }
        if (hasAnyHopperBukkitListeners()) {
            return false;
        }
        if (level == null || pos == null) {
            return false;
        }
        Object storage = ((io.izzel.arclight.common.bridge.core.world.level.entity.PersistentEntitySectionManagerBridge)
            level.entityManager).getSectionStorage();
        if (!(storage instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex.StorageBridge sb)) {
            return false;
        }
        double x = pos.getX();
        double y = pos.getY();
        double z = pos.getZ();
        return !sb.prts$hasItemEntitiesInBox(x, y, z, x + 1.0D, y + 2.0D, z + 1.0D);
    }

    private static boolean isHostOnlyVanillaCompatBe(@Nullable ServerLevel level,
                                                     @Nullable BlockPos pos,
                                                     @Nullable BlockEntity be) {
        if (be == null || be.isRemoved()) {
            return true;
        }
        return be.getClass().getName().startsWith("net.minecraft.")
            && !canRunVanillaCompatBeInTopologyWave(level, pos, be);
    }

    private static final ClassValue<Boolean> EXEMPT_HOST_MAIN_BE_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            if (name.startsWith("net.minecraft.")) {
                return Boolean.TRUE;
            }
            if (name.contains("Contraption") || name.contains("TrackObserver")
                    || name.contains("Signal") || name.contains("TrackTargeting")
                    || name.contains("StationBlockEntity")) {
                return Boolean.TRUE;
            }
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                String cn = cur.getName();
                if (cn.equals("com.simibubi.create.content.trains.station.StationBlockEntity")
                        || cn.startsWith("com.simibubi.create.content.contraptions.")) {
                    return Boolean.TRUE;
                }
                for (Class<?> iface : cur.getInterfaces()) {
                    if (isExemptHostMainBeInterface(iface)) {
                        return Boolean.TRUE;
                    }
                }
            }
            return Boolean.FALSE;
        }
    };

    private static boolean isExemptHostMainBeInterface(Class<?> iface) {
        String n = iface.getName();
        if (n.equals("com.simibubi.create.content.contraptions.IControlContraption")
                || n.equals("com.simibubi.create.content.contraptions.IDisplayAssemblyExceptions")) {
            return true;
        }
        for (Class<?> parent : iface.getInterfaces()) {
            if (isExemptHostMainBeInterface(parent)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true for vanilla BEs and Create contraption/train/signal controllers that must never skip ticks. */
    static boolean isExemptHostMainBe(@Nullable BlockEntity be) {
        return be == null || EXEMPT_HOST_MAIN_BE_CLASS.get(be.getClass());
    }

    /** Whether a block entity participates in the 6-neighbor DEVICE_TRANSFER_NETWORK graph. */
    public static boolean isTransferDevice(BlockEntity be) {
        return be instanceof Container
            || be instanceof HopperBlockEntity
            || be instanceof AbstractFurnaceBlockEntity
            || be instanceof BrewingStandBlockEntity
            || be instanceof DispenserBlockEntity
            || be instanceof CrafterBlockEntity;
    }

    static boolean shouldBumpDeviceAddEpoch(boolean ticking, boolean adjacent,
                                            boolean vanillaPkg, Tier tier) {
        if (adjacent) {
            return true;
        }
        if (!ticking) {
            return false;
        }
        return !vanillaPkg || tier != Tier.COMPAT_MAIN;
    }

    /** Records BE addition/replacement in the world's identity table and device graph. */
    public static void onBlockEntityAdded(Level level, BlockEntity be) {
        if (!(level instanceof ServerLevel serverLevel) || be == null) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        BlockPos pos = be.getBlockPos();
        state.bumpGeneration(pos.asLong());
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        boolean primary = io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread();
        boolean ticking = !primary || serverLevel.shouldTickBlocksAt(pos);
        boolean adjacent = state.hasAdjacentDeviceNode(pos);
        boolean vanillaPkg = be.getClass().getName().startsWith("net.minecraft.");
        Tier tier = tierOf(be.getClass());
        if (!vanillaPkg) {
            boolean bumpAddedEpoch = shouldBumpCompatAddedEpoch(primary, ticking, state.cachedModWave, chunkKey);
            state.trackCompatAdded(pos.asLong(), bumpAddedEpoch);
            state.markCompatChunkDirty(chunkKey);
            if (adjacent) {
                state.deviceMutationEpoch.incrementAndGet();
                state.deviceAddEpoch.incrementAndGet();
            }
        } else if (tier != Tier.COMPAT_MAIN) {
            state.deviceMutationEpoch.incrementAndGet();
            if (ticking || adjacent) {
                state.deviceAddEpoch.incrementAndGet();
            }
            if (KernelSettings.modParallelFast() && isModDagUnifiableVanillaBe(be)) {
                boolean bumpAddedEpoch = shouldBumpCompatAddedEpoch(primary, ticking, state.cachedModWave, chunkKey);
                state.trackCompatAdded(pos.asLong(), bumpAddedEpoch);
                state.markCompatChunkDirty(chunkKey);
            }
        }
        if (isTransferDevice(be)) {
            boolean bumpDeviceEpoch = shouldBumpDeviceAddEpoch(ticking, adjacent, vanillaPkg, tier);
            state.addDeviceNode(pos, bumpDeviceEpoch);
            if (bumpDeviceEpoch) {
                state.compatStructureEpoch.incrementAndGet();
            }
            state.markCompatChunkDirty(chunkKey);
        }
    }

    private static boolean shouldBumpCompatAddedEpoch(ServerLevel serverLevel, WorldGraphState state,
                                                      BlockPos pos, long chunkKey) {
        if (!io.izzel.arclight.common.mod.server.ArclightServer.isPrimaryThread()) {
            return true;
        }
        return shouldBumpCompatAddedEpoch(true, serverLevel.shouldTickBlocksAt(pos),
            state.cachedModWave, chunkKey);
    }

    static boolean shouldBumpCompatAddedEpoch(boolean primaryThread, boolean chunkTicking,
                                              @Nullable CachedModWave cached, long chunkKey) {
        if (!primaryThread || chunkTicking || cached == null || cached.boundedWave == null) {
            return true;
        }
        if (cached.boundedWave.ownsChunkWithinRadius(chunkKey, 1)) {
            return true;
        }
        return cached.laneWave != null && cached.laneWave.ownsChunkWithinRadius(chunkKey, 1);
    }

    /** Records BE removal in the world's identity table and device graph. */
    public static void onBlockEntityRemoved(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel serverLevel) || pos == null) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        long posLong = pos.asLong();
        state.bumpGeneration(posLong);
        state.trackCompatRemoved(posLong);
        state.removeDeviceNode(posLong);
        state.tickerRemovalObserved.set(true);
        state.markCompatChunkDirty(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** Records bulk BE clearing during chunk unload. */
    public static void onChunkBlockEntitiesCleared(Level level, Collection<BlockPos> positions) {
        if (!(level instanceof ServerLevel serverLevel) || positions == null || positions.isEmpty()) {
            return;
        }
        WorldGraphState state = worldState(serverLevel);
        for (BlockPos pos : positions) {
            if (pos != null) {
                state.bumpGeneration(pos.asLong());
            }
        }
        state.removeDeviceNodesBatch(positions);
        state.trackCompatRemovedBatch(positions);
        state.tickerRemovalObserved.set(true);
        state.markCompatChunksDirty(positions);
    }

    /** Fast lock-free lookup of an already-materialized BlockEntity inside the active BE component. */
    @Nullable
    public static BlockEntity readComponentBlockEntity(Level level, BlockPos pos) {
        Scope scope = current();
        if (scope == null || !scope.ownsDevicePosition(level, pos)) {
            return null;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }
        LevelChunk chunk = serverLevel.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) {
            return null;
        }
        return chunk.getBlockEntities().get(pos);
    }

    /** Partitions parallel BE entries into independent ordered components using device-graph ids
     * plus 2-block proximity so coupled hoppers/double-chests/furnaces never split across threads. */
    public static List<List<Entry>> partitionEntries(List<Entry> entries) {
        int n = entries.size();
        if (n == 0) {
            return List.of();
        }
        PartitionScratch scratch = PARTITION_SCRATCH.get();
        scratch.prepare(n);
        int[] parent = scratch.parent;
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        Long2IntOpenHashMap netToFirst = scratch.netToFirst;
        Long2IntOpenHashMap cellToFirst = scratch.cellToFirst;

        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            long netId = e.networkComponentId();
            if (netId != Long.MIN_VALUE) {
                int prev = netToFirst.putIfAbsent(netId, i);
                if (prev >= 0) {
                    union(parent, prev, i);
                }
            }
            BlockPos pos = e.pos();
            int bx = Math.floorDiv(pos.getX(), 3);
            int by = Math.floorDiv(pos.getY(), 3);
            int bz = Math.floorDiv(pos.getZ(), 3);
            long ownCell = BlockPos.asLong(bx, by, bz);
            int prevSame = cellToFirst.putIfAbsent(ownCell, i);
            if (prevSame >= 0) {
                union(parent, prevSame, i);
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        int neighbor = cellToFirst.get(BlockPos.asLong(bx + dx, by + dy, bz + dz));
                        if (neighbor >= 0) {
                            union(parent, neighbor, i);
                        }
                    }
                }
            }
        }

        int[] rootToGroup = scratch.rootToGroup;
        Arrays.fill(rootToGroup, 0, n, -1);
        List<List<Entry>> groups = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int root = find(parent, i);
            int gIdx = rootToGroup[root];
            if (gIdx < 0) {
                gIdx = groups.size();
                rootToGroup[root] = gIdx;
                groups.add(new ArrayList<>(4));
            }
            groups.get(gIdx).add(entries.get(i));
        }
        return groups;
    }

    /** Executes ServerLevel's blockEntityTickers list using graph-partitioned parallel waves for
     * admitted vanilla BEs and server-thread execution for COMPAT_MAIN / unknown mod BEs.
     * Returns true when this runtime processed the entire list; false leaves vanilla iteration. */
    public static boolean runTickBlockEntities(ServerLevel level,
                                               List<TickingBlockEntity> blockEntityTickers,
                                               boolean runsNormally) {
        if (!KernelSettings.entityParallel() || level == null || active()) {
            if (level != null) {
                ensureDagDrainedAndResetSeq(level);
            }
            return false;
        }
        int total = blockEntityTickers.size();
        if (total < MIN_PARALLEL_BES || !runsNormally) {
            ensureDagDrainedAndResetSeq(level);
            return false;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() <= 1) {
            ensureDagDrainedAndResetSeq(level);
            return false;
        }

        WorldGraphState state = worldState(level);
        if (total >= 256 && tryExecuteSteadyStateFastPath(level, state, pool, blockEntityTickers, total)) {
            return true;
        }
        state.steadySnapshot = null;
        state.tickerRemovalObserved.set(false);
        long scanTickerListEpoch = state.tickerListEpoch.get();
        long scanTickingRangeEpoch = currentTickingRangeEpoch(level);
        long scanRebindEpoch = combinedRebindEpoch(state);
        long scanCompatAddedEpoch = state.compatAddedEpoch.get();
        long scanDeviceAddEpoch = state.deviceAddEpoch.get();
        int scanRuleVer = ModTopologyRuleRegistry.version();
        long scanCircuitVer = ModCircuitBreaker.version();
        long scanAdaptiveVer = AdaptiveFootprintRegistry.version();
        Long2LongOpenHashMap deviceComponents = null;

        CachedModWave preCached = state.cachedModWave;
        List<Entry> parallelEntries = new ArrayList<>(Math.min(total, 64));
        int compatInitCap = preCached != null ? Math.max(16, preCached.liveCount + 16) : Math.min(total, 256);
        List<TickingBlockEntity> compatTickers = new ArrayList<>(compatInitCap);
        List<TrackedSpawner> trackedSpawners = null;
        LongOpenHashSet allTrackedBeChunks = total >= 256 ? new LongOpenHashSet(256) : null;
        String worldId = level.dimension().location().toString();
        boolean checkCachedMatch = total >= 256 && preCached != null
            && KernelSettings.modParallel()
            && !preCached.forceRebuild
            && preCached.ruleVersion == scanRuleVer
            && preCached.circuitVersion == scanCircuitVer
            && preCached.adaptiveVersion == scanAdaptiveVer
            && preCached.withinRefreshWindow(level.getGameTime());
        long expectedCachedWaveId = checkCachedMatch ? preCached.waveId : -1L;
        java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> preFallbackCache =
            checkCachedMatch ? preCached.fallbackResolvedCache : null;
        boolean allowParallelDelta = false;
        int maxParallelDelta = 0;
        long parallelBeWaveSeq = 0L;
        if (checkCachedMatch) {
            RegionTickDagRuntime.PreLaunchedBeDag peekedDag = RegionTickDagRuntime.peekActiveBeDag(worldId);
            boolean hasMatchingActiveDag = peekedDag != null && peekedDag.matchesToken(preCached);
            allowParallelDelta = scanCompatAddedEpoch == preCached.compatAddedEpoch
                || hasMatchingActiveDag
                || preCached.deltaStreak < CachedModWave.MAX_DELTA_STREAK;
            maxParallelDelta = allowParallelDelta ? Math.max(64, preCached.liveCount / 10) : 0;
            parallelBeWaveSeq = state.beginOrGetBeWaveSeq();
        }
        final boolean parallelCheckActive = checkCachedMatch;
        final boolean parallelAllowDelta = allowParallelDelta;
        final int parallelMaxDelta = maxParallelDelta;
        final long parallelSeq = parallelBeWaveSeq;
        java.util.concurrent.atomic.AtomicBoolean parallelMatchAborted =
            new java.util.concurrent.atomic.AtomicBoolean(!checkCachedMatch);
        List<TickingBlockEntity> preMatchedDelta = null;

        // Classify tickers, deduplicate tracked chunk keys, and pre-match CachedModWave in parallel
        // so Server thread avoids O(N) virtual getPos()/isRemoved() scans.
        int writeIdx = 0;
        boolean handoffToCompat = false;
        try {
            if (total >= 256) {
                TickScratch scratch = TICK_SCRATCH.get();
                scratch.ensureCapacity(total);
                TickingBlockEntity[] snap = scratch.snap;
                if (blockEntityTickers instanceof ArrayList<TickingBlockEntity> al) {
                    al.toArray(snap);
                } else {
                    for (int i = 0; i < total; i++) {
                        snap[i] = blockEntityTickers.get(i);
                    }
                }
                var players = level.players();
                int rawPlayers = players.size();
                double[] playerX = new double[rawPlayers];
                double[] playerY = new double[rawPlayers];
                double[] playerZ = new double[rawPlayers];
                int alivePlayers = 0;
                for (int p = 0; p < rawPlayers; p++) {
                    var sp = players.get(p);
                    if (!sp.isSpectator() && sp.isAlive()) {
                        playerX[alivePlayers] = sp.getX();
                        playerY[alivePlayers] = sp.getY();
                        playerZ[alivePlayers] = sp.getZ();
                        alivePlayers++;
                    }
                }
                final int finalAlivePlayers = alivePlayers;
                // 0 = removed, 1 = keep non-ticking/idle, 2 = compat ticking, 3 = parallel ticking,
                // 4 = inactive vanilla spawner, 5 = active vanilla spawner
                byte[] flags = scratch.flags;
                BlockEntity[] resolvedBes = scratch.resolvedBes;
                int gen = BE_CLASSIFY_GEN.incrementAndGet();
                if (gen == 0) {
                    gen = BE_CLASSIFY_GEN.incrementAndGet();
                }
                final int waveGen = gen;
                int workerSlots = pool.scanSlots(total, 64);
                LongOpenHashSet[] slotChunks = new LongOpenHashSet[workerSlots];
                int[] slotMatched = parallelCheckActive ? new int[workerSlots] : null;
                int[] slotFallback = parallelCheckActive ? new int[workerSlots] : null;
                // A slot may claim noncontiguous slices. Merge delta tickers in snapshot order.
                final int deltaFlag = 8;
                AtomicInteger totalDeltaCount = parallelCheckActive && parallelAllowDelta ? new AtomicInteger() : null;
                try {
                    pool.parallelForIndexed(total, 64, workerSlots, (slotIdx, from, to) -> {
                        ClassifyCache cc = BE_CLASSIFY_CACHE.get();
                        long[] cacheKeys = cc.keys;
                        int[] cacheGens = cc.gens;
                        byte[] cacheState = cc.states;
                        LongOpenHashSet localChunks = slotChunks[slotIdx];
                        if (localChunks == null) {
                            localChunks = new LongOpenHashSet(64);
                            slotChunks[slotIdx] = localChunks;
                        }
                        int localMatched = 0;
                        int localFallback = 0;
                        for (int i = from; i < to; i++) {
                            TickingBlockEntity ticker = snap[i];
                            if (ticker == null || ticker.isRemoved()) {
                                continue;
                            }
                            BlockPos pos = ticker.getPos();
                            long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                            localChunks.add(chunkKey);
                            int slot = (((int) chunkKey) ^ (((int) (chunkKey >>> 32)) * 31)) & 2047;
                            boolean ticking;
                            if (cacheGens[slot] == waveGen && cacheKeys[slot] == chunkKey) {
                                ticking = cacheState[slot] == 1;
                            } else {
                                ticking = level.shouldTickBlocksAt(pos);
                                cacheKeys[slot] = chunkKey;
                                cacheGens[slot] = waveGen;
                                cacheState[slot] = (byte) (ticking ? 1 : 2);
                            }
                            if (!ticking) {
                                flags[i] = 1;
                                continue;
                            }
                            BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                            byte classified;
                            if (be == null || be.isRemoved()) {
                                classified = 2;
                            } else if (be.getClass() == net.minecraft.world.level.block.entity.SpawnerBlockEntity.class) {
                                var spawner = ((net.minecraft.world.level.block.entity.SpawnerBlockEntity) be).getSpawner();
                                if (spawner.getClass().getName().startsWith("net.minecraft.")
                                    && (Object) spawner instanceof io.izzel.arclight.common.bridge.core.world.level.BaseSpawnerBridge sb) {
                                    int range = sb.bridge$requiredPlayerRange();
                                    resolvedBes[i] = be;
                                    if (!hasNearbyAlivePlayerFast(pos, range, playerX, playerY, playerZ, finalAlivePlayers)) {
                                        flags[i] = 4;
                                        continue;
                                    }
                                    classified = 5;
                                } else {
                                    classified = 2;
                                }
                            } else {
                                Tier tier = tierOf(be.getClass());
                                if (shouldRouteToModDag(level, pos, be, tier, KernelSettings.modParallelFast())) {
                                    classified = 2;
                                } else {
                                    resolvedBes[i] = be;
                                    flags[i] = 3;
                                    continue;
                                }
                            }
                            flags[i] = classified;
                            if (parallelCheckActive && (classified == 2 || classified == 5)
                                    && !parallelMatchAborted.get()) {
                                if (ticker instanceof TickerBridge tb) {
                                    tb.prts$setLiveCompatSeq(parallelSeq);
                                    if (tb.prts$cachedWaveId() == expectedCachedWaveId) {
                                        localMatched++;
                                    } else if (parallelAllowDelta) {
                                        if (totalDeltaCount.incrementAndGet() > parallelMaxDelta) {
                                            parallelMatchAborted.set(true);
                                        } else {
                                            flags[i] |= deltaFlag;
                                        }
                                    } else {
                                        parallelMatchAborted.set(true);
                                    }
                                } else if (preFallbackCache != null && preFallbackCache.containsKey(ticker)) {
                                    localFallback++;
                                    localMatched++;
                                } else if (parallelAllowDelta) {
                                    if (totalDeltaCount.incrementAndGet() > parallelMaxDelta) {
                                        parallelMatchAborted.set(true);
                                    } else {
                                        flags[i] |= deltaFlag;
                                    }
                                } else {
                                    parallelMatchAborted.set(true);
                                }
                            }
                        }
                        if (parallelCheckActive) {
                            slotMatched[slotIdx] += localMatched;
                            slotFallback[slotIdx] += localFallback;
                        }
                    });
                    for (int s = 0; s < workerSlots; s++) {
                        LongOpenHashSet sc = slotChunks[s];
                        if (sc != null && !sc.isEmpty()) {
                            allTrackedBeChunks.addAll(sc);
                        }
                    }
                    List<TickingBlockEntity> mergedDelta = null;
                    for (int i = 0; i < total; i++) {
                        byte f = flags[i];
                        if ((f & deltaFlag) != 0) {
                            f &= ~deltaFlag;
                            if (mergedDelta == null) {
                                mergedDelta = new ArrayList<>(Math.min(parallelMaxDelta, 16));
                            }
                            mergedDelta.add(snap[i]);
                        }
                        if (f == 0) {
                            continue;
                        }
                        TickingBlockEntity ticker = snap[i];
                        if (writeIdx != i) {
                            blockEntityTickers.set(writeIdx, ticker);
                        }
                        writeIdx++;
                        if (f == 2) {
                            compatTickers.add(ticker);
                        } else if (f == 4 || f == 5) {
                            if (resolvedBes[i] instanceof net.minecraft.world.level.block.entity.SpawnerBlockEntity sbe
                                    && (Object) sbe.getSpawner() instanceof io.izzel.arclight.common.bridge.core.world.level.BaseSpawnerBridge sb) {
                                if (trackedSpawners == null) {
                                    trackedSpawners = new ArrayList<>(4);
                                }
                                trackedSpawners.add(new TrackedSpawner(sbe.getBlockPos().immutable(),
                                    sb.bridge$requiredPlayerRange(), f == 5));
                            }
                            if (f == 5) {
                                compatTickers.add(ticker);
                            }
                        } else if (f == 3) {
                            if (deviceComponents == null) {
                                deviceComponents = state.components();
                            }
                            BlockPos pos = resolvedBes[i].getBlockPos();
                            long posLong = pos.asLong();
                            long netId = deviceComponents.get(posLong);
                            parallelEntries.add(new Entry(ticker, resolvedBes[i], pos, posLong,
                                state.currentGeneration(posLong), netId));
                        }
                    }
                    if (parallelCheckActive && !parallelMatchAborted.get()) {
                        int totalMatched = 0;
                        int totalFallback = 0;
                        for (int s = 0; s < workerSlots; s++) {
                            totalMatched += slotMatched[s];
                            totalFallback += slotFallback[s];
                        }
                        int deltaSize = mergedDelta != null ? mergedDelta.size() : 0;
                        int compatSize = compatTickers.size();
                        boolean sizeOk = compatSize <= preCached.liveCount + parallelMaxDelta
                            && (compatSize >= preCached.liveCount
                                || (preCached.liveCount - compatSize) * 5 < preCached.liveCount);
                        boolean fallbackOk = preFallbackCache == null
                            ? totalFallback == 0 : totalFallback == preFallbackCache.size();
                        boolean matchedOk = totalMatched >= preCached.liveCount
                            || (preCached.liveCount - totalMatched) * 5 < preCached.liveCount;
                        if (sizeOk && fallbackOk && matchedOk && deltaSize <= parallelMaxDelta) {
                            preMatchedDelta = mergedDelta != null ? mergedDelta : java.util.Collections.emptyList();
                        }
                    }
                } finally {
                    scratch.clearRefs(total);
                }
            } else {
                long[] chunkCacheKeys = new long[256];
                byte[] chunkCacheState = new byte[256];
                for (int i = 0; i < total; i++) {
                    TickingBlockEntity ticker = blockEntityTickers.get(i);
                    if (ticker.isRemoved()) {
                        continue;
                    }
                    if (writeIdx != i) {
                        blockEntityTickers.set(writeIdx, ticker);
                    }
                    writeIdx++;
                    BlockPos pos = ticker.getPos();
                    long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    int slot = (((int) chunkKey) ^ (((int) (chunkKey >>> 32)) * 31)) & 255;
                    boolean ticking;
                    if (chunkCacheKeys[slot] == chunkKey && chunkCacheState[slot] != 0) {
                        ticking = chunkCacheState[slot] == 1;
                    } else {
                        ticking = level.shouldTickBlocksAt(pos);
                        chunkCacheKeys[slot] = chunkKey;
                        chunkCacheState[slot] = (byte) (ticking ? 1 : 2);
                    }
                    if (!ticking) {
                        continue;
                    }
                    BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                    if (be == null || be.isRemoved()) {
                        compatTickers.add(ticker);
                        continue;
                    }
                    Tier tier = tierOf(be.getClass());
                    if (shouldRouteToModDag(level, pos, be, tier, KernelSettings.modParallelFast())) {
                        compatTickers.add(ticker);
                    } else {
                        if (deviceComponents == null) {
                            deviceComponents = state.components();
                        }
                        long posLong = pos.asLong();
                        long netId = deviceComponents.get(posLong);
                        parallelEntries.add(new Entry(ticker, be, pos, posLong,
                            state.currentGeneration(posLong), netId));
                    }
                }
            }
            if (writeIdx < total) {
                blockEntityTickers.subList(writeIdx, total).clear();
            }

            LongOpenHashSet vanillaBeChunks = collectVanillaBeChunks(parallelEntries);
            PreparedVanillaPlan vanillaPlan = parallelEntries.isEmpty()
                ? null : buildVanillaPlan(parallelEntries);
            if (vanillaPlan != null) {
                executePreparedVanillaPlan(level, worldId, state, pool, vanillaPlan);
            }
            RegionTickDagRuntime.releaseAllVanillaGates(worldId);
            handoffToCompat = true;
            List<TickingBlockEntity> steadyDeltaNew = runCompatOrModWave(
                level, state, compatTickers, vanillaBeChunks,
                preMatchedDelta != null ? preCached : null, preMatchedDelta);
            if (writeIdx >= 256 && scanTickingRangeEpoch >= 0L
                    && state.cachedModWave != null
                    && !state.cachedModWave.forceRebuild
                    && state.cachedModWave.deltaStreak < CachedModWave.MAX_DELTA_STREAK
                    && combinedRebindEpoch(state) == scanRebindEpoch
                    && currentTickingRangeEpoch(level) == scanTickingRangeEpoch
                    && state.deviceAddEpoch.get() == scanDeviceAddEpoch
                    && ModTopologyRuleRegistry.version() == scanRuleVer
                    && ModCircuitBreaker.version() == scanCircuitVer
                    && AdaptiveFootprintRegistry.version() == scanAdaptiveVer) {
                boolean removedDuringWave = state.tickerRemovalObserved.getAndSet(false);
                TrackedSpawner[] spawnersArr = trackedSpawners != null
                    ? trackedSpawners.toArray(new TrackedSpawner[0]) : null;
                List<Entry> savedParallel = parallelEntries.isEmpty() ? null : parallelEntries;
                List<TickingBlockEntity> savedDelta = (steadyDeltaNew != null && !steadyDeltaNew.isEmpty())
                    ? steadyDeltaNew : null;
                SteadyStateSnapshot snap = new SteadyStateSnapshot(writeIdx, scanTickerListEpoch,
                    scanTickingRangeEpoch, scanRebindEpoch, scanCompatAddedEpoch, scanDeviceAddEpoch,
                    scanRuleVer, scanCircuitVer, scanAdaptiveVer,
                    savedParallel, vanillaPlan, spawnersArr, vanillaBeChunks, allTrackedBeChunks, savedDelta);
                if (removedDuringWave) {
                    snap.removalTicksObserved = 1;
                }
                state.steadySnapshot = snap;
            }
        } finally {
            if (parallelCheckActive && !handoffToCompat) {
                state.finishBeWaveSeq();
            }
        }
        return true;
    }

    private static boolean tryExecuteSteadyStateFastPath(ServerLevel level, WorldGraphState state,
                                                         WorkerPool pool,
                                                         List<TickingBlockEntity> blockEntityTickers,
                                                         int total) {
        SteadyStateSnapshot steady = state.steadySnapshot;
        CachedModWave cached = state.cachedModWave;
        if (steady == null || cached == null || cached.forceRebuild
                || cached.deltaStreak >= CachedModWave.MAX_DELTA_STREAK
                || total < steady.sourceListSize
                || (total - steady.sourceListSize) > SteadyStateSnapshot.MAX_TAIL_APPEND_DELTA
                || steady.steadyStreak >= SteadyStateSnapshot.VERIFY_INTERVAL
                || !KernelSettings.modParallel()) {
            if (steady == null || cached == null || cached.forceRebuild
                    || cached.deltaStreak >= CachedModWave.MAX_DELTA_STREAK
                    || steady.steadyStreak >= SteadyStateSnapshot.VERIFY_INTERVAL
                    || !KernelSettings.modParallel()) {
                STEADY_MISS_NO_SNAPSHOT.incrementAndGet();
            } else {
                STEADY_MISS_TAIL_DELTA.incrementAndGet();
            }
            return false;
        }
        if (state.tickerRemovalObserved.get()) {
            if (steady.removalTicksObserved >= SteadyStateSnapshot.MAX_REMOVAL_TICKS_BEFORE_COMPACT) {
                STEADY_MISS_REMOVAL_CAP.incrementAndGet();
                return false;
            }
            steady.removalTicksObserved++;
            state.tickerRemovalObserved.set(false);
        }
        long gameTime = level.getGameTime();
        if (!cached.withinRefreshWindow(gameTime)) {
            STEADY_MISS_WINDOW.incrementAndGet();
            return false;
        }
        long tickingRangeEpoch = currentTickingRangeEpoch(level);
        if (tickingRangeEpoch < 0L) {
            STEADY_MISS_TICKING_DRIFT.incrementAndGet();
            return false;
        }
        if (tickingRangeEpoch != steady.tickingRangeEpoch) {
            var cs = level.getChunkSource();
            var dm = cs != null && cs.chunkMap != null ? cs.chunkMap.getDistanceManager() : null;
            if (!((Object) dm instanceof OwnerReadDemand.TickingRangeEpochBridge bridge)
                    || !tryAbsorbNonBeTickingRangeDrift(bridge, steady, tickingRangeEpoch)) {
                STEADY_MISS_TICKING_DRIFT.incrementAndGet();
                return false;
            }
        }
        if (combinedRebindEpoch(state) != steady.rebindEpoch) {
            STEADY_MISS_REBIND.incrementAndGet();
            return false;
        }
        if (state.deviceAddEpoch.get() != steady.deviceMutationEpoch) {
            STEADY_MISS_DEVICE.incrementAndGet();
            return false;
        }
        if (ModTopologyRuleRegistry.version() != steady.ruleVersion
                || ModCircuitBreaker.version() != steady.circuitVersion
                || AdaptiveFootprintRegistry.version() != steady.adaptiveVersion) {
            STEADY_MISS_VERSION.incrementAndGet();
            return false;
        }
        long currentTickerListEpoch = state.tickerListEpoch.get();
        long currentCompatAddedEpoch = state.compatAddedEpoch.get();
        int tailDelta = total - steady.sourceListSize;
        if (tailDelta == 0) {
            if (currentTickerListEpoch != steady.tickerListEpoch) {
                STEADY_MISS_TICKER_EPOCH.incrementAndGet();
                return false;
            }
        } else {
            int existingDelta = steady.savedDeltaNew != null ? steady.savedDeltaNew.size() : 0;
            if (existingDelta + tailDelta > SteadyStateSnapshot.MAX_TAIL_APPEND_DELTA) {
                STEADY_MISS_TAIL_DELTA.incrementAndGet();
                return false;
            }
            List<TickingBlockEntity> appendedCompat = null;
            for (int i = steady.sourceListSize; i < total; i++) {
                TickingBlockEntity ticker = blockEntityTickers.get(i);
                if (ticker == null || ticker.isRemoved()) {
                    continue;
                }
                BlockPos pos = ticker.getPos();
                if (steady.allTrackedBeChunks != null) {
                    steady.allTrackedBeChunks.add(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
                }
                if (!level.shouldTickBlocksAt(pos)) {
                    continue;
                }
                BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                if (be != null && !be.isRemoved()) {
                    if (be.getClass() == net.minecraft.world.level.block.entity.SpawnerBlockEntity.class) {
                        STEADY_MISS_SPAWNER.incrementAndGet();
                        return false;
                    }
                    Tier tier = tierOf(be.getClass());
                    if (!shouldRouteToModDag(level, pos, be, tier, KernelSettings.modParallelFast())) {
                        STEADY_MISS_TAIL_DELTA.incrementAndGet();
                        return false;
                    }
                }
                if (appendedCompat == null) {
                    appendedCompat = new ArrayList<>(Math.min(tailDelta, 16));
                }
                appendedCompat.add(ticker);
            }
            if (appendedCompat != null && !appendedCompat.isEmpty()) {
                if (steady.savedDeltaNew == null) {
                    steady.savedDeltaNew = appendedCompat;
                } else {
                    List<TickingBlockEntity> merged = new ArrayList<>(
                        steady.savedDeltaNew.size() + appendedCompat.size());
                    merged.addAll(steady.savedDeltaNew);
                    merged.addAll(appendedCompat);
                    steady.savedDeltaNew = merged;
                }
            }
            steady.sourceListSize = total;
            steady.tickerListEpoch = currentTickerListEpoch;
            steady.compatAddedEpoch = currentCompatAddedEpoch;
        }
        if (anySpawnerStateFlipped(level, steady.trackedSpawners)) {
            STEADY_MISS_SPAWNER.incrementAndGet();
            return false;
        }
        String worldId = level.dimension().location().toString();
        if (steady.cachedVanillaPlan != null) {
            executePreparedVanillaPlan(level, worldId, state, pool, steady.cachedVanillaPlan);
        } else if (steady.cachedParallelEntries != null && !steady.cachedParallelEntries.isEmpty()) {
            executePreparedVanillaPlan(level, worldId, state, pool, buildVanillaPlan(steady.cachedParallelEntries));
        }
        RegionTickDagRuntime.releaseAllVanillaGates(worldId);
        long beWaveSeq = state.beginOrGetBeWaveSeq();
        try {
            markInlineTickersLiveSeq(cached.overlapInlineTickers, beWaveSeq);
            markInlineTickersLiveSeq(cached.laneOverlapInlineTickers, beWaveSeq);
            markInlineTickersLiveSeq(cached.inlineTickers, beWaveSeq);
            RegionTickDagRuntime.PreLaunchedBeDag dag =
                RegionTickDagRuntime.consumeActiveBeDag(worldId, cached);
            int executed = executeCachedModWave(level, cached, dag, beWaveSeq, false);
            if (steady.savedDeltaNew != null && !steady.savedDeltaNew.isEmpty()) {
                executeDeltaNewTickers(level, state, worldId, steady.savedDeltaNew,
                    state.mutationEpoch.get(), beWaveSeq);
                executed += steady.savedDeltaNew.size();
                cached.deltaStreak++;
                if (cached.deltaStreak >= CachedModWave.MAX_DELTA_STREAK) {
                    cached.forceRebuild = true;
                    state.steadySnapshot = null;
                    RegionTickDagRuntime.registerCachedBeWave(worldId, null, null, null, null,
                        null, 0L, 0, 0L, 0L, null, null);
                } else {
                    long latestAddedEpoch = state.compatAddedEpoch.get();
                    RegionTickDagRuntime.registerCachedBeWave(worldId, cached, cached.boundedWave,
                        cached.laneWave, steady.vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch,
                        steady.ruleVersion, steady.circuitVersion, steady.adaptiveVersion,
                        null, state::beginOrGetBeWaveSeq);
                }
            } else {
                long latestAddedEpoch = state.compatAddedEpoch.get();
                RegionTickDagRuntime.registerCachedBeWave(worldId, cached, cached.boundedWave,
                    cached.laneWave, steady.vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch,
                    steady.ruleVersion, steady.circuitVersion, steady.adaptiveVersion,
                    null, state::beginOrGetBeWaveSeq);
            }
            COMPAT_BES_EXECUTED.addAndGet(executed);
        } finally {
            state.finishBeWaveSeq();
        }
        steady.steadyStreak++;
        STEADY_ZERO_SCAN_HITS.incrementAndGet();
        return true;
    }

    private static void markInlineTickersLiveSeq(@Nullable TickingBlockEntity[] tickers, long beWaveSeq) {
        if (tickers == null) {
            return;
        }
        for (int i = 0; i < tickers.length; i++) {
            if (tickers[i] instanceof TickerBridge tb) {
                tb.prts$setLiveCompatSeq(beWaveSeq);
            }
        }
    }

    static boolean anySpawnerStateFlipped(ServerLevel level, @Nullable TrackedSpawner[] spawners) {
        if (spawners == null || spawners.length == 0) {
            return false;
        }
        var players = level.players();
        int rawPlayers = players.size();
        double[] px = new double[rawPlayers];
        double[] py = new double[rawPlayers];
        double[] pz = new double[rawPlayers];
        int alive = 0;
        for (int p = 0; p < rawPlayers; p++) {
            var sp = players.get(p);
            if (!sp.isSpectator() && sp.isAlive()) {
                px[alive] = sp.getX();
                py[alive] = sp.getY();
                pz[alive] = sp.getZ();
                alive++;
            }
        }
        for (int i = 0; i < spawners.length; i++) {
            TrackedSpawner ts = spawners[i];
            boolean nowActive = hasNearbyAlivePlayerFast(ts.pos(), ts.range(), px, py, pz, alive);
            if (nowActive != ts.wasActive()) {
                return true;
            }
        }
        return false;
    }

    static PreparedVanillaPlan buildVanillaPlan(List<Entry> parallelEntries) {
        if (parallelEntries.size() < MIN_PARALLEL_BES) {
            return new PreparedVanillaPlan(parallelEntries, true, null, null, null, null);
        }
        List<List<Entry>> components = partitionEntries(parallelEntries);
        if (components.size() <= 1) {
            return new PreparedVanillaPlan(parallelEntries, true, null, null, null, null);
        }
        int compCount = components.size();
        Long2IntOpenHashMap chunkTouchCount = new Long2IntOpenHashMap(compCount * 4);
        LongOpenHashSet[] compChunks = new LongOpenHashSet[compCount];
        LongOpenHashSet[] compPositions = new LongOpenHashSet[compCount];
        for (int i = 0; i < compCount; i++) {
            List<Entry> group = components.get(i);
            LongOpenHashSet touched = new LongOpenHashSet(4);
            LongOpenHashSet positions = new LongOpenHashSet(group.size() * 7);
            for (int j = 0, gn = group.size(); j < gn; j++) {
                BlockPos pos = group.get(j).pos();
                touched.add(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
                positions.add(pos.asLong());
                for (Direction d : Direction.values()) {
                    BlockPos np = pos.relative(d);
                    positions.add(np.asLong());
                    touched.add(ChunkPos.asLong(np.getX() >> 4, np.getZ() >> 4));
                }
            }
            compChunks[i] = touched;
            compPositions[i] = positions;
            var it = touched.iterator();
            while (it.hasNext()) {
                chunkTouchCount.addTo(it.nextLong(), 1);
            }
        }
        LongOpenHashSet[] exclusiveChunks = new LongOpenHashSet[compCount];
        for (int i = 0; i < compCount; i++) {
            LongOpenHashSet exclusive = new LongOpenHashSet(compChunks[i].size());
            var it = compChunks[i].iterator();
            while (it.hasNext()) {
                long ck = it.nextLong();
                if (chunkTouchCount.get(ck) == 1) {
                    exclusive.add(ck);
                }
            }
            exclusiveChunks[i] = exclusive;
        }
        return new PreparedVanillaPlan(parallelEntries, false, components, compChunks,
            exclusiveChunks, compPositions);
    }

    private static void executePreparedVanillaPlan(ServerLevel level, String worldId,
                                                   WorldGraphState state, WorkerPool pool,
                                                   PreparedVanillaPlan plan) {
        List<Entry> parallelEntries = plan.entries;
        if (parallelEntries.isEmpty()) {
            return;
        }
        if (plan.serialFallback || plan.components == null || parallelEntries.size() <= 32) {
            RegionTickDagRuntime.PreLaunchedBeDag inlineDag =
                RegionTickDagRuntime.peekActiveBeDag(worldId);
            for (int i = 0, n = parallelEntries.size(); i < n; i++) {
                TickingBlockEntity t = parallelEntries.get(i).ticker();
                if (t.isRemoved()) {
                    state.tickerRemovalObserved.set(true);
                } else {
                    PrtsPerfSampler.runTicker(worldId, t);
                }
            }
            if (inlineDag != null && inlineDag.macroRegionGateCount() >= 2) {
                for (int r = 0, mc = inlineDag.macroRegionGateCount(); r < mc; r++) {
                    inlineDag.releaseMacroRegionVanillaGate(r);
                }
            }
            return;
        }

        List<List<Entry>> components = plan.components;
        LongOpenHashSet[] compChunks = plan.compChunks;
        LongOpenHashSet[] exclusiveChunks = plan.exclusiveChunks;
        LongOpenHashSet[] compPositions = plan.componentPositions;
        int compCount = components.size();
        Scope[] scopes = new Scope[compCount];
        for (int i = 0; i < compCount; i++) {
            scopes[i] = new Scope(level, exclusiveChunks[i], compPositions[i]);
        }

        final long vanillaWaveEpoch = state.mutationEpoch.get();
        List<TickingBlockEntity> retries = new ArrayList<>(4);
        RegionTickDagRuntime.PreLaunchedBeDag activeDagForVanilla =
            RegionTickDagRuntime.peekActiveBeDag(worldId);
        final RegionTickDagRuntime.PreLaunchedBeDag vanillaDagRef =
            (activeDagForVanilla != null && activeDagForVanilla.macroRegionGateCount() >= 2)
                ? activeDagForVanilla : null;
        final long[] compRegionMasks;
        final java.util.concurrent.atomic.AtomicIntegerArray vanillaRegionRemaining;
        final AtomicLong vanillaRegionHasDeferred;
        if (vanillaDagRef != null) {
            RegionTopology.MacroRegionSnapshot topoSnap = vanillaDagRef.macroRegionSnapshot();
            int macroCount = vanillaDagRef.macroRegionGateCount();
            boolean subTiled = topoSnap.hasSubTiledComponents();
            compRegionMasks = new long[compCount];
            vanillaRegionRemaining = new java.util.concurrent.atomic.AtomicIntegerArray(macroCount);
            vanillaRegionHasDeferred = new AtomicLong();
            for (int i = 0; i < compCount; i++) {
                long rMask = 0L;
                var it = compChunks[i].iterator();
                while (it.hasNext()) {
                    long ck = it.nextLong();
                    if (subTiled) {
                        int cx = ChunkPos.getX(ck);
                        int cz = ChunkPos.getZ(ck);
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dz = -1; dz <= 1; dz++) {
                                int r = topoSnap.macroRegionOf(cx + dx, cz + dz);
                                if (r >= 0 && r < macroCount) {
                                    rMask |= (1L << r);
                                }
                            }
                        }
                    } else {
                        int r = topoSnap.macroRegionOfChunkPos(ck);
                        if (r >= 0 && r < macroCount) {
                            rMask |= (1L << r);
                        }
                    }
                }
                compRegionMasks[i] = rMask;
                long bits = rMask;
                while (bits != 0L) {
                    int r = Long.numberOfTrailingZeros(bits);
                    bits &= bits - 1L;
                    vanillaRegionRemaining.incrementAndGet(r);
                }
            }
            for (int r = 0; r < macroCount; r++) {
                if (vanillaRegionRemaining.get(r) == 0) {
                    vanillaDagRef.releaseMacroRegionVanillaGate(r);
                }
            }
        } else {
            compRegionMasks = null;
            vanillaRegionRemaining = null;
            vanillaRegionHasDeferred = null;
        }
        AtomicLong compDeque = new AtomicLong(compCount & 0xFFFFFFFFL);
        WaveBarrier wave = new WaveBarrier(compCount);
        java.util.function.IntConsumer runComponent = idx -> {
            boolean hadRetry = runComponentOnWorker(level, worldId, state, vanillaWaveEpoch,
                components.get(idx), scopes[idx], retries);
            if (vanillaDagRef != null) {
                notifyVanillaComponentDone(vanillaDagRef, compRegionMasks[idx],
                    scopes[idx].hasDeferredWork() || hadRetry, vanillaRegionRemaining, vanillaRegionHasDeferred);
            }
        };
        int workers = Math.min(pool.count(), compCount);
        int submitted = pool.submitFastFanout(workers, wave.guard(() -> {
            int doneLocal = 0;
            int idx;
            while (wave.accepting() && (idx = claimCompHead(compDeque)) >= 0) {
                runComponent.accept(idx);
                doneLocal++;
            }
            wave.complete(doneLocal);
        }));
        if (submitted == 0) {
            for (int i = 0, n = parallelEntries.size(); i < n; i++) {
                TickingBlockEntity t = parallelEntries.get(i).ticker();
                if (t.isRemoved()) {
                    state.tickerRemovalObserved.set(true);
                } else {
                    PrtsPerfSampler.runTicker(worldId, t);
                }
            }
        } else {
            java.util.function.BooleanSupplier stealer = null;
            boolean hostSteal = WorkerPool.hostStealParallelWorkEnabled();
            if (hostSteal || Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
                stealer = () -> {
                    int stolen = claimCompTail(compDeque);
                    if (stolen >= 0) {
                        runComponent.accept(stolen);
                        wave.complete(1);
                        return true;
                    }
                    return hostSteal && activeDagForVanilla != null && activeDagForVanilla.tryStealTailOnHost();
                };
            }
            try {
                wave.awaitAfter(null, true, stealer, 0L);
            } catch (Throwable failure) {
                if (activeDagForVanilla != null) {
                    activeDagForVanilla.drainAfterFailure(failure);
                }
                throw failure;
            }
            for (int i = 0; i < compCount; i++) {
                scopes[i].flushOnServerThread();
            }
            PARALLEL_WAVES.incrementAndGet();
            PARALLEL_COMPONENTS.addAndGet(compCount);
            PARALLEL_BES_EXECUTED.addAndGet(parallelEntries.size());
        }

        synchronized (retries) {
            for (int i = 0, n = retries.size(); i < n; i++) {
                TickingBlockEntity retry = retries.get(i);
                if (!retry.isRemoved()) {
                    PrtsPerfSampler.runTicker(worldId, retry);
                }
            }
        }
        if (vanillaDagRef != null && vanillaRegionHasDeferred != null) {
            long deferredBits = vanillaRegionHasDeferred.get();
            while (deferredBits != 0L) {
                int r = Long.numberOfTrailingZeros(deferredBits);
                deferredBits &= deferredBits - 1L;
                vanillaDagRef.releaseMacroRegionVanillaGate(r);
            }
        }
    }

    private static int claimCompHead(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            long next = (((long) (head + 1)) << 32) | (tail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return head;
            }
        }
    }

    private static int claimCompTail(AtomicLong deque) {
        while (true) {
            long cur = deque.get();
            int head = (int) (cur >>> 32);
            int tail = (int) cur;
            if (head >= tail) {
                return -1;
            }
            int nextTail = tail - 1;
            long next = (((long) head) << 32) | (nextTail & 0xFFFFFFFFL);
            if (deque.compareAndSet(cur, next)) {
                return nextTail;
            }
        }
    }

    /** Returns true for pure self-contained vanilla block entities that never mutate block states
     * or neighbor containers and therefore need not stall adjacent mod BE DAG chunks. */
    public static boolean isSelfContainedVanillaBe(BlockEntity be) {
        return be instanceof net.minecraft.world.level.block.entity.BellBlockEntity
            || be instanceof net.minecraft.world.level.block.entity.EnchantingTableBlockEntity
            || be instanceof net.minecraft.world.level.block.entity.BeaconBlockEntity
            || be instanceof SignBlockEntity;
    }

    private static LongOpenHashSet collectVanillaBeChunks(List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return null;
        }
        LongOpenHashSet set = null;
        for (int i = 0, n = entries.size(); i < n; i++) {
            Entry e = entries.get(i);
            BlockEntity be = e.blockEntity();
            if (isSelfContainedVanillaBe(be)) {
                continue;
            }
            if (set == null) {
                set = new LongOpenHashSet(Math.min(n, 64));
            }
            BlockPos vp = e.pos();
            set.add(ChunkPos.asLong(vp.getX() >> 4, vp.getZ() >> 4));
            if ((be instanceof HopperBlockEntity || be instanceof CrafterBlockEntity)
                    && ((vp.getX() & 15) == 0 || (vp.getX() & 15) == 15
                        || (vp.getZ() & 15) == 0 || (vp.getZ() & 15) == 15)) {
                if (be instanceof HopperBlockEntity) {
                    BlockPos above = vp.above();
                    set.add(ChunkPos.asLong(above.getX() >> 4, above.getZ() >> 4));
                    Direction facing = be.getBlockState().getOptionalValue(HopperBlock.FACING).orElse(Direction.DOWN);
                    BlockPos target = vp.relative(facing);
                    set.add(ChunkPos.asLong(target.getX() >> 4, target.getZ() >> 4));
                } else {
                    FrontAndTop ori = be.getBlockState().getOptionalValue(BlockStateProperties.ORIENTATION).orElse(null);
                    if (ori != null) {
                        BlockPos target = vp.relative(ori.front());
                        set.add(ChunkPos.asLong(target.getX() >> 4, target.getZ() >> 4));
                    }
                }
            }
        }
        return set;
    }

    private static void ensureDagDrainedAndResetSeq(ServerLevel level) {
        String worldId = level.dimension().location().toString();
        RegionTickDagRuntime.ensureDrained(worldId);
        WorldGraphState state = WORLDS.get(worldId);
        if (state != null) {
            state.finishBeWaveSeq();
        }
    }

    @Nullable
    private static List<TickingBlockEntity> runCompatOrModWave(
            ServerLevel level, WorldGraphState state,
            List<TickingBlockEntity> compatTickers,
            it.unimi.dsi.fastutil.longs.LongOpenHashSet vanillaBeChunks,
            @Nullable CachedModWave fastMatchedCached,
            @Nullable List<TickingBlockEntity> preMatchedDelta) {
        String worldIdEarly = level.dimension().location().toString();
        int count = compatTickers.size();
        if (count == 0) {
            RegionTickDagRuntime.ensureDrained(worldIdEarly);
            state.finishBeWaveSeq();
            return null;
        }
        if (!KernelSettings.modParallel() || count < 2) {
            RegionTickDagRuntime.ensureDrained(worldIdEarly);
            state.finishBeWaveSeq();
            for (int i = 0; i < count; i++) {
                TickingBlockEntity compat = compatTickers.get(i);
                if (!compat.isRemoved()) {
                    PrtsPerfSampler.runTicker(worldIdEarly, compat);
                }
            }
            COMPAT_BES_EXECUTED.addAndGet(count);
            return null;
        }
        long beWaveSeq = state.beginOrGetBeWaveSeq();
        try {
            return runCompatOrModWaveWithSeq(level, state, worldIdEarly, compatTickers,
                vanillaBeChunks, beWaveSeq, fastMatchedCached, preMatchedDelta);
        } finally {
            state.finishBeWaveSeq();
        }
    }

    @Nullable
    private static List<TickingBlockEntity> runCompatOrModWaveWithSeq(
            ServerLevel level, WorldGraphState state,
            String worldIdEarly,
            List<TickingBlockEntity> compatTickers,
            it.unimi.dsi.fastutil.longs.LongOpenHashSet vanillaBeChunks,
            long beWaveSeq,
            @Nullable CachedModWave fastMatchedCached,
            @Nullable List<TickingBlockEntity> preMatchedDelta) {
        int count = compatTickers.size();
        long gameTime = level.getGameTime();
        long epoch = state.mutationEpoch.get();
        long compatAddedEpoch = state.compatAddedEpoch.get();
        long compatStructureEpoch = state.compatStructureEpoch.get();
        int ruleVer = ModTopologyRuleRegistry.version();
        long circuitVer = ModCircuitBreaker.version();
        long adaptiveVer = AdaptiveFootprintRegistry.version();

        CachedModWave cached = state.cachedModWave;
        List<TickingBlockEntity> deltaNew;
        if (fastMatchedCached != null && fastMatchedCached == cached && preMatchedDelta != null
                && !cached.forceRebuild && cached.withinRefreshWindow(gameTime)
                && cached.ruleVersion == ruleVer && cached.circuitVersion == circuitVer
                && cached.adaptiveVersion == adaptiveVer) {
            // Parallel classification already proved matchWithDelta invariants and stamped
            // liveCompatSeq on every live TickerBridge compat ticker.
            deltaNew = preMatchedDelta;
        } else {
            RegionTickDagRuntime.PreLaunchedBeDag peekedDag =
                cached != null ? RegionTickDagRuntime.peekActiveBeDag(worldIdEarly) : null;
            boolean hasMatchingActiveDag = peekedDag != null && peekedDag.matchesToken(cached);
            boolean allowDelta = cached != null
                && (compatAddedEpoch == cached.compatAddedEpoch || hasMatchingActiveDag
                    || cached.deltaStreak < CachedModWave.MAX_DELTA_STREAK);
            deltaNew = cached != null
                ? cached.matchWithDelta(compatTickers, ruleVer, circuitVer, adaptiveVer, gameTime, beWaveSeq, allowDelta)
                : null;
        }
        if (deltaNew != null) {
            RegionTickDagRuntime.PreLaunchedBeDag dag =
                RegionTickDagRuntime.consumeActiveBeDag(worldIdEarly, cached);
            int executed = executeCachedModWave(level, cached, dag, beWaveSeq, false);
            if (deltaNew.isEmpty()) {
                cached.deltaStreak = 0;
                state.drainDirtyCompatChunks();
                long latestAddedEpoch = state.compatAddedEpoch.get();
                RegionTickDagRuntime.registerCachedBeWave(worldIdEarly, cached, cached.boundedWave,
                    cached.laneWave, vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch,
                    ruleVer, circuitVer, adaptiveVer, null, state::beginOrGetBeWaveSeq);
            } else {
                executeDeltaNewTickers(level, state, worldIdEarly, deltaNew, epoch, beWaveSeq);
                executed += deltaNew.size();
                cached.deltaStreak++;
                long latestAddedEpoch = state.compatAddedEpoch.get();
                if (cached.deltaStreak >= CachedModWave.MAX_DELTA_STREAK) {
                    cached.forceRebuild = true;
                    RegionTickDagRuntime.registerCachedBeWave(worldIdEarly, null, null, null, null,
                        null, 0L, 0, 0L, 0L, null, null);
                } else {
                    RegionTickDagRuntime.registerCachedBeWave(worldIdEarly, cached, cached.boundedWave,
                        cached.laneWave, vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch,
                        ruleVer, circuitVer, adaptiveVer, null, state::beginOrGetBeWaveSeq);
                }
            }
            COMPAT_BES_EXECUTED.addAndGet(executed);
            return deltaNew;
        }
        LongOpenHashSet drainedDirtyChunks = state.drainDirtyCompatChunks();
        List<Runnable> fallbackBucket = new ArrayList<>(0);
        boolean drainedHadExecuted = RegionTickDagRuntime.drainActiveBeDagForFallback(
            worldIdEarly,
            act -> !(act instanceof TickerAction ta && ta.ticker instanceof TickerBridge),
            fallbackBucket);
        List<Runnable> nonBridgeExecutedActions = fallbackBucket.isEmpty() ? null : fallbackBucket;
        if (cached == null || cached.compatStructureEpoch != compatStructureEpoch) {
            state.lastMutationTick = gameTime;
        }

        String worldId = worldIdEarly;
        RegionTopology.MacroRegionSnapshot topoSnap = RegionTopologyWiring.snapshot(worldId);
        if (cached != null
                && cached.ruleVersion == ruleVer
                && cached.circuitVersion == circuitVer
                && cached.adaptiveVersion == adaptiveVer
                && cached.withinRefreshWindow(gameTime)
                && topoSnap != null && topoSnap.regionCount() >= 2) {
            CachedModWave incremental = tryBuildIncrementalModWave(level, worldId, state, cached, compatTickers,
                drainedDirtyChunks, topoSnap, epoch, compatAddedEpoch, compatStructureEpoch,
                ruleVer, circuitVer, adaptiveVer, beWaveSeq);
            if (incremental != null) {
                state.cachedModWave = incremental;
                int executed;
                if (drainedHadExecuted && nonBridgeExecutedActions != null) {
                    executed = executeRemainingCompatAfterDrain(level, incremental, beWaveSeq, nonBridgeExecutedActions);
                } else {
                    executed = executeCachedModWave(level, incremental, null, beWaveSeq, false);
                }
                long latestAddedEpoch = state.compatAddedEpoch.get();
                RegionTickDagRuntime.registerCachedBeWave(worldId, incremental, incremental.boundedWave,
                    incremental.laneWave, vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch,
                    ruleVer, circuitVer, adaptiveVer, null, state::beginOrGetBeWaveSeq);
                COMPAT_BES_EXECUTED.addAndGet(executed);
                return null;
            }
        }
        long nextWaveId = NEXT_CACHED_WAVE_ID.incrementAndGet();
        List<ModTopologyWaveRuntime.WorkUnit> boundedUnits = new ArrayList<>(count);
        List<ModTopologyWaveRuntime.WorkUnit> laneUnits = null;
        List<TickingBlockEntity> laneTickers = null;
        List<TickingBlockEntity> inlineTickers = null;
        TickingBlockEntity[] snapshot = new TickingBlockEntity[count];
        java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> fallbackCache = null;
        int liveCount = 0;
        WorkerPool pool = SharedRuntime.shared().pool();
        if (count >= 128 && pool != null && pool.accepting() && pool.count() >= 2) {
            final Long2LongOpenHashMap precomputedComponents = state.deviceNodesSnapshot.isEmpty()
                ? EMPTY_COMPONENTS : state.components();
            final ModTopologyWaveRuntime.WorkUnit[] resolvedUnits = new ModTopologyWaveRuntime.WorkUnit[count];
            final long[] resolvedChunkKeys = new long[count];
            final byte[] kinds = new byte[count];
            final long expectedEpoch = epoch;
            for (int i = 0; i < count; i++) {
                snapshot[i] = compatTickers.get(i);
            }
            pool.parallelFor(count, 64, (from, to) -> {
                for (int i = from; i < to; i++) {
                    TickingBlockEntity ticker = snapshot[i];
                    if (ticker == null || ticker.isRemoved()) {
                        continue;
                    }
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    resolvedChunkKeys[i] = ck;
                    BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                    if (isHostOnlyVanillaCompatBe(level, pos, be)) {
                        kinds[i] = 1;
                        continue;
                    }
                    long posLong = pos.asLong();
                    long expectedGen = state.currentGeneration(posLong);
                    long spatialComp = state.containsDeviceNode(posLong)
                        ? precomputedComponents.get(posLong) : Long.MIN_VALUE;
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        be, worldId, pos, spatialComp, ModDomain.Kind.BLOCK_ENTITY);
                    if (!res.tier().allowsParallelWave()) {
                        kinds[i] = 1;
                        continue;
                    }
                    long[] seedChunk = buildBlockEntitySeedChunks(pos, res.footprintRadius());
                    resolvedUnits[i] = new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.BLOCK_ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seedChunk, res.footprintRadius(),
                        pos.getY() >> 4,
                        new TickerAction(ticker, be, state, posLong, expectedEpoch, expectedGen));
                    kinds[i] = res.tier() == ModDomain.Tier.L1_LANE ? (byte) 3 : (byte) 2;
                }
            });
            for (int i = 0; i < count; i++) {
                byte k = kinds[i];
                if (k == 0) {
                    continue;
                }
                TickingBlockEntity ticker = snapshot[i];
                ResolvedEntry entry;
                if (k == 2) {
                    boundedUnits.add(resolvedUnits[i]);
                    entry = new ResolvedEntry(k, resolvedChunkKeys[i], resolvedUnits[i]);
                } else if (k == 3) {
                    if (laneUnits == null) {
                        laneUnits = new ArrayList<>(32);
                        laneTickers = new ArrayList<>(32);
                    }
                    laneUnits.add(resolvedUnits[i]);
                    laneTickers.add(ticker);
                    entry = new ResolvedEntry(k, resolvedChunkKeys[i], resolvedUnits[i]);
                } else {
                    if (inlineTickers == null) {
                        inlineTickers = new ArrayList<>(8);
                    }
                    inlineTickers.add(ticker);
                    entry = new ResolvedEntry(k, resolvedChunkKeys[i], null);
                }
                liveCount++;
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setLiveCompatSeq(beWaveSeq);
                    tb.prts$setCachedWave(nextWaveId, entry);
                } else {
                    if (fallbackCache == null) {
                        fallbackCache = new java.util.IdentityHashMap<>(16);
                    }
                    fallbackCache.put(ticker, entry);
                }
            }
        } else {
            Long2LongOpenHashMap deviceComponents = null;
            for (int i = 0; i < count; i++) {
                TickingBlockEntity ticker = compatTickers.get(i);
                snapshot[i] = ticker;
                if (ticker == null || ticker.isRemoved()) {
                    continue;
                }
                BlockPos pos = ticker.getPos();
                long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                ResolvedEntry entry;
                if (isHostOnlyVanillaCompatBe(level, pos, be)) {
                    if (inlineTickers == null) {
                        inlineTickers = new ArrayList<>(8);
                    }
                    inlineTickers.add(ticker);
                    entry = new ResolvedEntry((byte) 1, ck, null);
                } else {
                    long posLong = pos.asLong();
                    long expectedGen = state.currentGeneration(posLong);
                    long spatialComp = Long.MIN_VALUE;
                    if (state.containsDeviceNode(posLong)) {
                        if (deviceComponents == null) {
                            deviceComponents = state.components();
                        }
                        spatialComp = deviceComponents.get(posLong);
                    }
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        be, worldId, pos, spatialComp, ModDomain.Kind.BLOCK_ENTITY);
                    if (!res.tier().allowsParallelWave()) {
                        if (inlineTickers == null) {
                            inlineTickers = new ArrayList<>(8);
                        }
                        inlineTickers.add(ticker);
                        entry = new ResolvedEntry((byte) 1, ck, null);
                    } else {
                        long[] seedChunk = buildBlockEntitySeedChunks(pos, res.footprintRadius());
                        String circuitKey = res.circuitKey();
                        final long expectedEpoch = epoch;
                        ModTopologyWaveRuntime.WorkUnit unit = new ModTopologyWaveRuntime.WorkUnit(
                            worldId, circuitKey, ModDomain.Kind.BLOCK_ENTITY, res.tier(),
                            res.topologyKey(), res.processMutexKey(), seedChunk, res.footprintRadius(),
                            pos.getY() >> 4,
                            new TickerAction(ticker, be, state, posLong, expectedEpoch, expectedGen));
                        if (res.tier() == ModDomain.Tier.L1_LANE) {
                            if (laneUnits == null) {
                                laneUnits = new ArrayList<>(32);
                                laneTickers = new ArrayList<>(32);
                            }
                            laneUnits.add(unit);
                            laneTickers.add(ticker);
                            entry = new ResolvedEntry((byte) 3, ck, unit);
                        } else {
                            boundedUnits.add(unit);
                            entry = new ResolvedEntry((byte) 2, ck, unit);
                        }
                    }
                }
                liveCount++;
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setLiveCompatSeq(beWaveSeq);
                    tb.prts$setCachedWave(nextWaveId, entry);
                } else {
                    if (fallbackCache == null) {
                        fallbackCache = new java.util.IdentityHashMap<>(16);
                    }
                    fallbackCache.put(ticker, entry);
                }
            }
        }

        ModTopologyWaveRuntime.PreparedWave boundedWave = null;
        ModTopologyWaveRuntime.PreparedWave laneWave = null;
        TickingBlockEntity[] overlapArr = null;
        TickingBlockEntity[] laneOverlapArr = null;
        TickingBlockEntity[] inlineArr = null;
        boolean overlapRanDuringBuild = false;
        boolean canOffloadBuild = boundedUnits.size() >= 32
            && pool != null && pool.accepting() && pool.count() >= 2
            && !ModWaveScope.active();
        if (canOffloadBuild) {
            boolean separateLane = laneUnits != null && !laneUnits.isEmpty()
                && RegionTickDagRuntime.enabled();
            if (inlineTickers != null && !inlineTickers.isEmpty() && !drainedHadExecuted) {
                LongOpenHashSet workerFootprint = new LongOpenHashSet(Math.max(16, boundedUnits.size() * 2));
                collectUnitFootprints(worldId, boundedUnits, workerFootprint);
                if (laneUnits != null && !laneUnits.isEmpty()) {
                    collectUnitFootprints(worldId, laneUnits, workerFootprint);
                }
                List<TickingBlockEntity> preDisjoint = null;
                List<TickingBlockEntity> remainingInline = null;
                for (int i = 0, in = inlineTickers.size(); i < in; i++) {
                    TickingBlockEntity ticker = inlineTickers.get(i);
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!chunkWithinFootprintRadius(ck, workerFootprint, 2)) {
                        if (preDisjoint == null) {
                            preDisjoint = new ArrayList<>(8);
                        }
                        preDisjoint.add(ticker);
                    } else {
                        if (remainingInline == null) {
                            remainingInline = new ArrayList<>(8);
                        }
                        remainingInline.add(ticker);
                    }
                }
                if (preDisjoint != null) {
                    overlapArr = preDisjoint.toArray(new TickingBlockEntity[0]);
                    inlineTickers = remainingInline;
                }
            }
            final List<ModTopologyWaveRuntime.WorkUnit> boundedFinal = boundedUnits;
            final List<ModTopologyWaveRuntime.WorkUnit> laneFinal = separateLane ? laneUnits : null;
            var built = new ModTopologyWaveRuntime.PreparedWave[2];
            var build = pool.launchRanges(laneFinal != null ? 2 : 1, 1, 2, (from, to) -> {
                for (int i = from; i < to; i++) {
                    built[i] = ModTopologyWaveRuntime.prepareWave(worldId, i == 0 ? boundedFinal : laneFinal);
                }
            });
            TickingBlockEntity[] disjoint = overlapArr;
            build.awaitAfter(disjoint == null ? null : () -> runOverlapInlineTickers(level, disjoint, beWaveSeq),
                false, Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread ? build::tryRunOne : null, 0L);
            overlapRanDuringBuild = disjoint != null;
            boundedWave = built[0];
            if (laneFinal != null) {
                laneWave = built[1];
                if (boundedWave != null && !boundedWave.allMutexFree()) {
                    List<ModTopologyWaveRuntime.WorkUnit> deferredLane = new ArrayList<>(laneFinal.size());
                    boundedWave = ModTopologyWaveRuntime.mergeNonBridgingLaneUnits(
                        boundedWave, laneFinal, deferredLane);
                    laneWave = deferredLane.isEmpty()
                        ? null : ModTopologyWaveRuntime.prepareWave(worldId, deferredLane);
                }
            } else if (laneUnits != null && !laneUnits.isEmpty()) {
                List<ModTopologyWaveRuntime.WorkUnit> deferredLane = new ArrayList<>(laneUnits.size());
                boundedWave = ModTopologyWaveRuntime.mergeNonBridgingLaneUnits(
                    boundedWave, laneUnits, deferredLane);
                if (!deferredLane.isEmpty()) {
                    laneWave = ModTopologyWaveRuntime.prepareWave(worldId, deferredLane);
                }
            }
        } else {
            boundedWave = boundedUnits.isEmpty()
                ? null : ModTopologyWaveRuntime.prepareWave(worldId, boundedUnits);
            if (laneUnits != null && !laneUnits.isEmpty()) {
                if (boundedWave != null) {
                    if (RegionTickDagRuntime.enabled() && boundedWave.allMutexFree()) {
                        // Keep boundedWave strictly mutex-free so RegionTickDagRuntime pre-launches
                        // both bounded and lane BE waves concurrently with the entity phase.
                        laneWave = ModTopologyWaveRuntime.prepareWave(worldId, laneUnits);
                    } else {
                        List<ModTopologyWaveRuntime.WorkUnit> deferredLane = new ArrayList<>(laneUnits.size());
                        boundedWave = ModTopologyWaveRuntime.mergeNonBridgingLaneUnits(boundedWave, laneUnits, deferredLane);
                        if (!deferredLane.isEmpty()) {
                            laneWave = ModTopologyWaveRuntime.prepareWave(worldId, deferredLane);
                        }
                    }
                } else if (laneUnits.size() < MIN_MOD_LANE_WAVE_UNITS) {
                    for (int i = 0, ln = laneTickers.size(); i < ln; i++) {
                        TickingBlockEntity folded = laneTickers.get(i);
                        BlockPos pos = folded.getPos();
                        ResolvedEntry inlineEntry = new ResolvedEntry((byte) 1,
                            ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), null);
                        if (folded instanceof TickerBridge tb) {
                            tb.prts$setCachedWave(nextWaveId, inlineEntry);
                        } else if (fallbackCache != null) {
                            fallbackCache.put(folded, inlineEntry);
                        }
                    }
                    if (inlineTickers == null) {
                        inlineTickers = laneTickers;
                    } else {
                        inlineTickers.addAll(laneTickers);
                    }
                } else {
                    laneWave = ModTopologyWaveRuntime.prepareWave(worldId, laneUnits);
                }
            }
        }
        if (inlineTickers != null && !inlineTickers.isEmpty()) {
            List<TickingBlockEntity> remainingInline = inlineTickers;
            if (overlapArr == null && boundedWave != null && boundedWave.islandCount() >= 1) {
                List<TickingBlockEntity> disjoint = null;
                List<TickingBlockEntity> postWave = null;
                for (int i = 0, in = remainingInline.size(); i < in; i++) {
                    TickingBlockEntity ticker = remainingInline.get(i);
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    // Require a +/-2 chunk buffer around every active bounded and lane worker island
                    // before overlapping L0_MAIN inline BEs on the host thread.
                    if (!boundedWave.ownsChunkWithinRadius(ck, 2)
                            && (laneWave == null || !laneWave.ownsChunkWithinRadius(ck, 2))) {
                        if (disjoint == null) {
                            disjoint = new ArrayList<>(8);
                        }
                        disjoint.add(ticker);
                    } else {
                        if (postWave == null) {
                            postWave = new ArrayList<>(8);
                        }
                        postWave.add(ticker);
                    }
                }
                overlapArr = disjoint == null ? null : disjoint.toArray(new TickingBlockEntity[0]);
                remainingInline = postWave;
            }
            if (remainingInline != null && !remainingInline.isEmpty() && laneWave != null && laneWave.islandCount() >= 1) {
                List<TickingBlockEntity> laneDisjoint = null;
                List<TickingBlockEntity> postLane = null;
                for (int i = 0, in = remainingInline.size(); i < in; i++) {
                    TickingBlockEntity ticker = remainingInline.get(i);
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!laneWave.ownsChunkWithinRadius(ck, 2)) {
                        if (laneDisjoint == null) {
                            laneDisjoint = new ArrayList<>(8);
                        }
                        laneDisjoint.add(ticker);
                    } else {
                        if (postLane == null) {
                            postLane = new ArrayList<>(8);
                        }
                        postLane.add(ticker);
                    }
                }
                laneOverlapArr = laneDisjoint == null ? null : laneDisjoint.toArray(new TickingBlockEntity[0]);
                remainingInline = postLane;
            }
            inlineArr = remainingInline == null || remainingInline.isEmpty()
                ? null : remainingInline.toArray(new TickingBlockEntity[0]);
        }

        CachedModWave built = new CachedModWave(nextWaveId, liveCount, snapshot, fallbackCache,
            boundedWave, laneWave, overlapArr, laneOverlapArr, inlineArr,
            compatAddedEpoch, compatStructureEpoch, ruleVer, circuitVer, adaptiveVer,
            gameTime, state.lastMutationTick);
        state.cachedModWave = built;
        int executed;
        if (drainedHadExecuted && nonBridgeExecutedActions != null) {
            executed = executeRemainingCompatAfterDrain(level, built, beWaveSeq, nonBridgeExecutedActions);
        } else {
            executed = executeCachedModWave(level, built, null, beWaveSeq, overlapRanDuringBuild);
        }
        long latestAddedEpoch = state.compatAddedEpoch.get();
        RegionTickDagRuntime.registerCachedBeWave(worldId, built, built.boundedWave, built.laneWave,
            vanillaBeChunks, state.compatAddedEpoch::get, latestAddedEpoch, ruleVer, circuitVer, adaptiveVer,
            null, state::beginOrGetBeWaveSeq);
        COMPAT_BES_EXECUTED.addAndGet(executed);
        return null;
    }

    private static void collectUnitFootprints(String worldId, List<ModTopologyWaveRuntime.WorkUnit> units,
                                              LongOpenHashSet out) {
        for (int i = 0, n = units.size(); i < n; i++) {
            ModTopologyWaveRuntime.WorkUnit u = units.get(i);
            long[] seeds = u.initialChunks();
            int halo = u.haloRadius();
            if (seeds != null) {
                for (long sc : seeds) {
                    if (halo <= 0) {
                        out.add(sc);
                    } else {
                        int cx = ChunkPos.getX(sc);
                        int cz = ChunkPos.getZ(sc);
                        for (int dx = -halo; dx <= halo; dx++) {
                            for (int dz = -halo; dz <= halo; dz++) {
                                out.add(ChunkPos.asLong(cx + dx, cz + dz));
                            }
                        }
                    }
                }
            }
            String aKey = u.adaptiveKey();
            if (!aKey.isEmpty() && !aKey.equals(u.circuitGroup())) {
                AdaptiveFootprintRegistry.copyInto(worldId, aKey, out);
            }
        }
    }

    private static boolean chunkWithinFootprintRadius(long ck, LongOpenHashSet footprint, int radius) {
        if (footprint == null || footprint.isEmpty()) {
            return false;
        }
        int cx = ChunkPos.getX(ck);
        int cz = ChunkPos.getZ(ck);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (footprint.contains(ChunkPos.asLong(cx + dx, cz + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void notifyVanillaComponentDone(RegionTickDagRuntime.PreLaunchedBeDag dag,
                                                   long regionMask, boolean hasDeferred,
                                                   java.util.concurrent.atomic.AtomicIntegerArray remaining,
                                                   AtomicLong deferredMask) {
        if (regionMask == 0L) {
            return;
        }
        if (hasDeferred) {
            long prev;
            do {
                prev = deferredMask.get();
            } while ((prev & regionMask) != regionMask
                && !deferredMask.compareAndSet(prev, prev | regionMask));
        }
        long bits = regionMask;
        while (bits != 0L) {
            int r = Long.numberOfTrailingZeros(bits);
            bits &= bits - 1L;
            if (remaining.decrementAndGet(r) == 0 && (deferredMask.get() & (1L << r)) == 0L) {
                dag.releaseMacroRegionVanillaGate(r);
            }
        }
    }

    /** Rebuilds only the mutated macro-regions of a cached mod BE wave, reusing resolved WorkUnits
     * and prebuilt SuperIslands/ChunkDagPlans for every untouched macro-region. */
    @Nullable
    static CachedModWave tryBuildIncrementalModWave(@Nullable ServerLevel level,
                                                    String worldId, WorldGraphState state,
                                                    CachedModWave prev,
                                                    List<TickingBlockEntity> compatTickers,
                                                    @Nullable LongOpenHashSet drainedDirtyChunks,
                                                    RegionTopology.MacroRegionSnapshot topoSnap,
                                                    long epoch, long compatAddedEpoch,
                                                    long compatStructureEpoch, int ruleVer,
                                                    long circuitVer, long adaptiveVer,
                                                    long beWaveSeq) {
        int macroCount = Math.min(topoSnap.regionCount(), 64);
        int count = compatTickers.size();
        long dirtyRegionMask = 0L;
        LongOpenHashSet dirtyUnknownChunks = null;
        if (drainedDirtyChunks != null) {
            var it = drainedDirtyChunks.iterator();
            while (it.hasNext()) {
                long ck = it.nextLong();
                int r = topoSnap.macroRegionOfChunkPos(ck);
                if (r >= 0 && r < macroCount) {
                    dirtyRegionMask |= (1L << r);
                } else {
                    if (dirtyUnknownChunks == null) {
                        dirtyUnknownChunks = new LongOpenHashSet(8);
                    }
                    dirtyUnknownChunks.add(ck);
                }
            }
        }

        // Identify brand-new and removed tickers via wave metadata without IdentityHashMap churn.
        WorkerPool pool = SharedRuntime.shared().pool();
        boolean useParallelScan = count >= 512 && pool != null && pool.accepting() && pool.count() >= 2;
        TickingBlockEntity[] snapshot = compatTickers.toArray(new TickingBlockEntity[count]);
        int seenFromPrev = 0;
        boolean prevHasFallback = prev.fallbackResolvedCache != null;
        if (useParallelScan) {
            int slots = pool.scanSlots(count, 64);
            int[] slotSeen = new int[slots];
            long[] slotDirtyMask = new long[slots];
            LongOpenHashSet[] slotUnknown = new LongOpenHashSet[slots];
            final java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> prevFb = prev.fallbackResolvedCache;
            final long prevWaveId = prev.waveId;
            pool.parallelForIndexed(count, 64, slots, (slot, from, to) -> {
                int localSeen = 0;
                long localMask = 0L;
                LongOpenHashSet localUnknown = slotUnknown[slot];
                for (int i = from; i < to; i++) {
                    TickingBlockEntity ticker = snapshot[i];
                    if (ticker == null || ticker.isRemoved()) {
                        continue;
                    }
                    boolean inPrev;
                    if (ticker instanceof TickerBridge tb) {
                        tb.prts$setLiveCompatSeq(beWaveSeq);
                        inPrev = tb.prts$cachedWaveId() == prevWaveId && tb.prts$cachedResolvedEntry() != null;
                    } else {
                        inPrev = prevHasFallback && prevFb.containsKey(ticker);
                    }
                    if (inPrev) {
                        localSeen++;
                    } else {
                        BlockPos pos = ticker.getPos();
                        long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                        int r = topoSnap.macroRegionOfChunkPos(ck);
                        if (r >= 0 && r < macroCount) {
                            localMask |= (1L << r);
                        } else {
                            if (localUnknown == null) {
                                localUnknown = new LongOpenHashSet(8);
                                slotUnknown[slot] = localUnknown;
                            }
                            localUnknown.add(ck);
                        }
                    }
                }
                slotSeen[slot] += localSeen;
                slotDirtyMask[slot] |= localMask;
            });
            for (int s = 0; s < slots; s++) {
                seenFromPrev += slotSeen[s];
                dirtyRegionMask |= slotDirtyMask[s];
                if (slotUnknown[s] != null) {
                    if (dirtyUnknownChunks == null) {
                        dirtyUnknownChunks = slotUnknown[s];
                    } else {
                        dirtyUnknownChunks.addAll(slotUnknown[s]);
                    }
                }
            }
        } else {
            for (int i = 0; i < count; i++) {
                TickingBlockEntity ticker = snapshot[i];
                if (ticker == null || ticker.isRemoved()) {
                    continue;
                }
                boolean inPrev;
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setLiveCompatSeq(beWaveSeq);
                    inPrev = tb.prts$cachedWaveId() == prev.waveId && tb.prts$cachedResolvedEntry() != null;
                } else {
                    inPrev = prevHasFallback && prev.fallbackResolvedCache.containsKey(ticker);
                }
                if (inPrev) {
                    seenFromPrev++;
                } else {
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    int r = topoSnap.macroRegionOfChunkPos(ck);
                    if (r >= 0 && r < macroCount) {
                        dirtyRegionMask |= (1L << r);
                    } else {
                        if (dirtyUnknownChunks == null) {
                            dirtyUnknownChunks = new LongOpenHashSet(8);
                        }
                        dirtyUnknownChunks.add(ck);
                    }
                }
            }
        }
        if (seenFromPrev != prev.liveCount) {
            TickingBlockEntity[] prevTickers = prev.tickers;
            if (useParallelScan && !prevHasFallback && prevTickers.length >= 512) {
                int slots = pool.scanSlots(prevTickers.length, 64);
                long[] slotDirtyMask = new long[slots];
                LongOpenHashSet[] slotUnknown = new LongOpenHashSet[slots];
                final long prevWaveId = prev.waveId;
                pool.parallelForIndexed(prevTickers.length, 64, slots, (slot, from, to) -> {
                    long localMask = 0L;
                    LongOpenHashSet localUnknown = slotUnknown[slot];
                    for (int i = from; i < to; i++) {
                        TickingBlockEntity prevTicker = prevTickers[i];
                        if (prevTicker instanceof TickerBridge tb
                                && tb.prts$liveCompatSeq() != beWaveSeq
                                && tb.prts$cachedWaveId() == prevWaveId) {
                            ResolvedEntry prevEntry = (ResolvedEntry) tb.prts$cachedResolvedEntry();
                            if (prevEntry != null) {
                                long ck = prevEntry.chunkKey;
                                int r = topoSnap.macroRegionOfChunkPos(ck);
                                if (r >= 0 && r < macroCount) {
                                    localMask |= (1L << r);
                                } else {
                                    if (localUnknown == null) {
                                        localUnknown = new LongOpenHashSet(8);
                                        slotUnknown[slot] = localUnknown;
                                    }
                                    localUnknown.add(ck);
                                }
                            }
                        }
                    }
                    slotDirtyMask[slot] |= localMask;
                });
                for (int s = 0; s < slots; s++) {
                    dirtyRegionMask |= slotDirtyMask[s];
                    if (slotUnknown[s] != null) {
                        if (dirtyUnknownChunks == null) {
                            dirtyUnknownChunks = slotUnknown[s];
                        } else {
                            dirtyUnknownChunks.addAll(slotUnknown[s]);
                        }
                    }
                }
            } else {
                java.util.Set<TickingBlockEntity> fallbackLive = null;
                for (int i = 0; i < prevTickers.length; i++) {
                    TickingBlockEntity prevTicker = prevTickers[i];
                    if (prevTicker == null) {
                        continue;
                    }
                    boolean stillLive;
                    ResolvedEntry prevEntry;
                    if (prevTicker instanceof TickerBridge tb) {
                        stillLive = tb.prts$liveCompatSeq() == beWaveSeq;
                        prevEntry = tb.prts$cachedWaveId() == prev.waveId
                            ? (ResolvedEntry) tb.prts$cachedResolvedEntry() : null;
                    } else {
                        if (fallbackLive == null) {
                            fallbackLive = collectNonBridgeLive(compatTickers);
                        }
                        stillLive = fallbackLive.contains(prevTicker);
                        prevEntry = prevHasFallback ? prev.fallbackResolvedCache.get(prevTicker) : null;
                    }
                    if (!stillLive && prevEntry != null) {
                        long ck = prevEntry.chunkKey;
                        int r = topoSnap.macroRegionOfChunkPos(ck);
                        if (r >= 0 && r < macroCount) {
                            dirtyRegionMask |= (1L << r);
                        } else {
                            if (dirtyUnknownChunks == null) {
                                dirtyUnknownChunks = new LongOpenHashSet(8);
                            }
                            dirtyUnknownChunks.add(ck);
                        }
                    }
                }
            }
        }
        long allRegionsMask = macroCount == 64 ? -1L : ((1L << macroCount) - 1L);
        if ((dirtyRegionMask & allRegionsMask) == allRegionsMask) {
            return null;
        }

        long nextWaveId = NEXT_CACHED_WAVE_ID.incrementAndGet();
        java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> nextFallbackCache = null;
        List<ModTopologyWaveRuntime.WorkUnit> dirtyBounded = new ArrayList<>(32);
        List<ModTopologyWaveRuntime.WorkUnit> dirtyLane = null;
        List<TickingBlockEntity> inlineTickers = null;
        LongOpenHashSet dirtyFootprintChunks = new LongOpenHashSet(16);
        java.util.Set<String> dirtyTopoKeys = null;
        Long2LongOpenHashMap deviceComponents = null;
        List<TickingBlockEntity> dirtyTickers = new ArrayList<>(32);
        int reusedCount = 0;
        int liveCount = 0;

        if (useParallelScan && !prevHasFallback) {
            // Preserve the serial path's ordering even when slices finish out of order.
            final byte dirty = 1, reused = 2, inline = 3;
            byte[] decisions = new byte[count];
            final long finalDirtyMask = dirtyRegionMask;
            final LongOpenHashSet finalDirtyUnknown = dirtyUnknownChunks;
            final long prevWaveId = prev.waveId;
            pool.parallelFor(count, 64, (from, to) -> {
                for (int i = from; i < to; i++) {
                    TickingBlockEntity ticker = snapshot[i];
                    if (ticker == null || ticker.isRemoved()) {
                        continue;
                    }
                    ResolvedEntry old = (ticker instanceof TickerBridge tb && tb.prts$cachedWaveId() == prevWaveId)
                        ? (ResolvedEntry) tb.prts$cachedResolvedEntry() : null;
                    boolean clean = false;
                    if (old != null) {
                        int r = topoSnap.macroRegionOfChunkPos(old.chunkKey);
                        if (r >= 0 && r < macroCount) {
                            clean = (finalDirtyMask & (1L << r)) == 0L;
                        } else {
                            clean = finalDirtyUnknown == null || !finalDirtyUnknown.contains(old.chunkKey);
                        }
                    }
                    if (clean) {
                        ((TickerBridge) ticker).prts$setCachedWave(nextWaveId, old);
                        decisions[i] = old.kind == 1 ? inline : reused;
                    } else {
                        decisions[i] = dirty;
                    }
                }
            });
            for (int i = 0; i < count; i++) {
                byte decision = decisions[i];
                if (decision == 0) {
                    continue;
                }
                liveCount++;
                if (decision == dirty) {
                    dirtyTickers.add(snapshot[i]);
                    continue;
                }
                reusedCount++;
                if (decision == inline) {
                    if (inlineTickers == null) {
                        inlineTickers = new ArrayList<>(8);
                    }
                    inlineTickers.add(snapshot[i]);
                }
            }
        } else {
            for (int i = 0; i < count; i++) {
                TickingBlockEntity ticker = snapshot[i];
                if (ticker == null || ticker.isRemoved()) {
                    continue;
                }
                ResolvedEntry old = lookupResolvedEntry(ticker, prev.waveId, prev.fallbackResolvedCache);
                boolean clean = false;
                if (old != null) {
                    int r = topoSnap.macroRegionOfChunkPos(old.chunkKey);
                    if (r >= 0 && r < macroCount) {
                        clean = (dirtyRegionMask & (1L << r)) == 0L;
                    } else {
                        clean = dirtyUnknownChunks == null || !dirtyUnknownChunks.contains(old.chunkKey);
                    }
                }
                liveCount++;
                if (clean) {
                    if (ticker instanceof TickerBridge tb) {
                        tb.prts$setCachedWave(nextWaveId, old);
                    } else {
                        if (nextFallbackCache == null) {
                            nextFallbackCache = new java.util.IdentityHashMap<>(16);
                        }
                        nextFallbackCache.put(ticker, old);
                    }
                    reusedCount++;
                    if (old.kind == 1) {
                        if (inlineTickers == null) {
                            inlineTickers = new ArrayList<>(8);
                        }
                        inlineTickers.add(ticker);
                    }
                    continue;
                }
                dirtyTickers.add(ticker);
            }
        }
        if (reusedCount == 0) {
            return null;
        }
        int dirtyCount = dirtyTickers.size();
        if (dirtyCount >= 64 && pool != null && pool.accepting() && pool.count() >= 2) {
            final Long2LongOpenHashMap precomputedComponents = state.deviceNodesSnapshot.isEmpty()
                ? EMPTY_COMPONENTS : state.components();
            final TickingBlockEntity[] dirtyArr = dirtyTickers.toArray(new TickingBlockEntity[dirtyCount]);
            final ModTopologyWaveRuntime.WorkUnit[] resolvedUnits = new ModTopologyWaveRuntime.WorkUnit[dirtyCount];
            final long[] resolvedChunkKeys = new long[dirtyCount];
            final byte[] kinds = new byte[dirtyCount];
            pool.parallelFor(dirtyCount, 32, (from, to) -> {
                for (int i = from; i < to; i++) {
                    TickingBlockEntity ticker = dirtyArr[i];
                    BlockPos pos = ticker.getPos();
                    resolvedChunkKeys[i] = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                    if (isHostOnlyVanillaCompatBe(level, pos, be)) {
                        kinds[i] = 1;
                        continue;
                    }
                    long posLong = pos.asLong();
                    long expectedGen = state.currentGeneration(posLong);
                    long spatialComp = state.containsDeviceNode(posLong)
                        ? precomputedComponents.get(posLong) : Long.MIN_VALUE;
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        be, worldId, pos, spatialComp, ModDomain.Kind.BLOCK_ENTITY);
                    if (!res.tier().allowsParallelWave()) {
                        kinds[i] = 1;
                        continue;
                    }
                    long[] seedChunk = buildBlockEntitySeedChunks(pos, res.footprintRadius());
                    resolvedUnits[i] = new ModTopologyWaveRuntime.WorkUnit(
                        worldId, res.circuitKey(), ModDomain.Kind.BLOCK_ENTITY, res.tier(),
                        res.topologyKey(), res.processMutexKey(), seedChunk, res.footprintRadius(),
                        pos.getY() >> 4,
                        new TickerAction(ticker, be, state, posLong, epoch, expectedGen));
                    kinds[i] = res.tier() == ModDomain.Tier.L1_LANE ? (byte) 3 : (byte) 2;
                }
            });
            for (int i = 0; i < dirtyCount; i++) {
                TickingBlockEntity ticker = dirtyArr[i];
                byte k = kinds[i];
                ResolvedEntry nextEntry;
                if (k == 1) {
                    if (inlineTickers == null) {
                        inlineTickers = new ArrayList<>(8);
                    }
                    inlineTickers.add(ticker);
                    nextEntry = new ResolvedEntry((byte) 1, resolvedChunkKeys[i], null);
                } else {
                    ModTopologyWaveRuntime.WorkUnit unit = resolvedUnits[i];
                    for (long sc : unit.initialChunks()) {
                        dirtyFootprintChunks.add(sc);
                    }
                    if (unit.topologyKey() != null && !unit.topologyKey().isEmpty()) {
                        if (dirtyTopoKeys == null) {
                            dirtyTopoKeys = new java.util.HashSet<>(8);
                        }
                        dirtyTopoKeys.add(unit.topologyKey());
                    }
                    if (k == 3) {
                        if (dirtyLane == null) {
                            dirtyLane = new ArrayList<>(16);
                        }
                        dirtyLane.add(unit);
                    } else {
                        dirtyBounded.add(unit);
                    }
                    nextEntry = new ResolvedEntry(k, resolvedChunkKeys[i], unit);
                }
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setCachedWave(nextWaveId, nextEntry);
                } else {
                    if (nextFallbackCache == null) {
                        nextFallbackCache = new java.util.IdentityHashMap<>(16);
                    }
                    nextFallbackCache.put(ticker, nextEntry);
                }
            }
        } else {
            for (int i = 0; i < dirtyCount; i++) {
                TickingBlockEntity ticker = dirtyTickers.get(i);
                BlockPos pos = ticker.getPos();
                long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
                ResolvedEntry nextEntry;
                if (isHostOnlyVanillaCompatBe(level, pos, be)) {
                    if (inlineTickers == null) {
                        inlineTickers = new ArrayList<>(8);
                    }
                    inlineTickers.add(ticker);
                    nextEntry = new ResolvedEntry((byte) 1, ck, null);
                } else {
                    long posLong = pos.asLong();
                    long expectedGen = state.currentGeneration(posLong);
                    long spatialComp = Long.MIN_VALUE;
                    if (state.containsDeviceNode(posLong)) {
                        if (deviceComponents == null) {
                            deviceComponents = state.components();
                        }
                        spatialComp = deviceComponents.get(posLong);
                    }
                    ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                        be, worldId, pos, spatialComp, ModDomain.Kind.BLOCK_ENTITY);
                    if (!res.tier().allowsParallelWave()) {
                        if (inlineTickers == null) {
                            inlineTickers = new ArrayList<>(8);
                        }
                        inlineTickers.add(ticker);
                        nextEntry = new ResolvedEntry((byte) 1, ck, null);
                    } else {
                        long[] seedChunk = buildBlockEntitySeedChunks(pos, res.footprintRadius());
                        ModTopologyWaveRuntime.WorkUnit unit = new ModTopologyWaveRuntime.WorkUnit(
                            worldId, res.circuitKey(), ModDomain.Kind.BLOCK_ENTITY, res.tier(),
                            res.topologyKey(), res.processMutexKey(), seedChunk, res.footprintRadius(),
                            pos.getY() >> 4,
                            new TickerAction(ticker, be, state, posLong, epoch, expectedGen));
                        for (long sc : seedChunk) {
                            dirtyFootprintChunks.add(sc);
                        }
                        if (res.topologyKey() != null && !res.topologyKey().isEmpty()) {
                            if (dirtyTopoKeys == null) {
                                dirtyTopoKeys = new java.util.HashSet<>(8);
                            }
                            dirtyTopoKeys.add(res.topologyKey());
                        }
                        if (res.tier() == ModDomain.Tier.L1_LANE) {
                            if (dirtyLane == null) {
                                dirtyLane = new ArrayList<>(16);
                            }
                            dirtyLane.add(unit);
                            nextEntry = new ResolvedEntry((byte) 3, ck, unit);
                        } else {
                            dirtyBounded.add(unit);
                            nextEntry = new ResolvedEntry((byte) 2, ck, unit);
                        }
                    }
                }
                if (ticker instanceof TickerBridge tb) {
                    tb.prts$setCachedWave(nextWaveId, nextEntry);
                } else {
                    if (nextFallbackCache == null) {
                        nextFallbackCache = new java.util.IdentityHashMap<>(16);
                    }
                    nextFallbackCache.put(ticker, nextEntry);
                }
            }
        }

        RecomposePlan boundedPlan = extractRecomposePlan(
            prev.boundedWave, dirtyBounded, topoSnap, macroCount,
            dirtyRegionMask, dirtyUnknownChunks, dirtyFootprintChunks, dirtyTopoKeys,
            nextWaveId, nextFallbackCache);
        RecomposePlan lanePlan = extractRecomposePlan(
            prev.laneWave, dirtyLane, topoSnap, macroCount,
            dirtyRegionMask, dirtyUnknownChunks, dirtyFootprintChunks, dirtyTopoKeys,
            nextWaveId, nextFallbackCache);
        ModTopologyWaveRuntime.PreparedWave boundedWave;
        ModTopologyWaveRuntime.PreparedWave laneWave;
        int totalRebuildUnits = (boundedPlan != null ? boundedPlan.rebuildUnits.size() : 0)
            + (lanePlan != null ? lanePlan.rebuildUnits.size() : 0);
        if (totalRebuildUnits >= 32 && pool != null && pool.accepting() && pool.count() >= 2
                && !ModWaveScope.active()) {
            var built = new ModTopologyWaveRuntime.PreparedWave[2];
            var build = pool.launchRanges(2, 1, 2, (from, to) -> {
                for (int i = from; i < to; i++) {
                    RecomposePlan plan = i == 0 ? boundedPlan : lanePlan;
                    if (plan != null) {
                        built[i] = executeRecomposePlan(worldId, plan);
                    }
                }
            });
            build.awaitAfter(null, false,
                Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread ? build::tryRunOne : null, 0L);
            boundedWave = built[0];
            laneWave = built[1];
        } else {
            boundedWave = boundedPlan != null ? executeRecomposePlan(worldId, boundedPlan) : null;
            laneWave = lanePlan != null ? executeRecomposePlan(worldId, lanePlan) : null;
        }

        TickingBlockEntity[] overlapArr = null;
        TickingBlockEntity[] laneOverlapArr = null;
        TickingBlockEntity[] inlineArr = null;
        if (inlineTickers != null && !inlineTickers.isEmpty()) {
            List<TickingBlockEntity> remainingInline = inlineTickers;
            if (boundedWave != null && boundedWave.islandCount() >= 1) {
                List<TickingBlockEntity> disjoint = null;
                List<TickingBlockEntity> postWave = null;
                for (int i = 0, in = remainingInline.size(); i < in; i++) {
                    TickingBlockEntity ticker = remainingInline.get(i);
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!boundedWave.ownsChunkWithinRadius(ck, 2)
                            && (laneWave == null || !laneWave.ownsChunkWithinRadius(ck, 2))) {
                        if (disjoint == null) {
                            disjoint = new ArrayList<>(8);
                        }
                        disjoint.add(ticker);
                    } else {
                        if (postWave == null) {
                            postWave = new ArrayList<>(8);
                        }
                        postWave.add(ticker);
                    }
                }
                overlapArr = disjoint == null ? null : disjoint.toArray(new TickingBlockEntity[0]);
                remainingInline = postWave;
            }
            if (remainingInline != null && !remainingInline.isEmpty() && laneWave != null && laneWave.islandCount() >= 1) {
                List<TickingBlockEntity> laneDisjoint = null;
                List<TickingBlockEntity> postLane = null;
                for (int i = 0, in = remainingInline.size(); i < in; i++) {
                    TickingBlockEntity ticker = remainingInline.get(i);
                    BlockPos pos = ticker.getPos();
                    long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
                    if (!laneWave.ownsChunkWithinRadius(ck, 2)) {
                        if (laneDisjoint == null) {
                            laneDisjoint = new ArrayList<>(8);
                        }
                        laneDisjoint.add(ticker);
                    } else {
                        if (postLane == null) {
                            postLane = new ArrayList<>(8);
                        }
                        postLane.add(ticker);
                    }
                }
                laneOverlapArr = laneDisjoint == null ? null : laneDisjoint.toArray(new TickingBlockEntity[0]);
                remainingInline = postLane;
            }
            inlineArr = remainingInline == null || remainingInline.isEmpty()
                ? null : remainingInline.toArray(new TickingBlockEntity[0]);
        }

        INCREMENTAL_CACHE_REBUILDS.incrementAndGet();
        INCREMENTAL_UNITS_REUSED.addAndGet(reusedCount);
        return new CachedModWave(nextWaveId, liveCount, snapshot, nextFallbackCache,
            boundedWave, laneWave, overlapArr, laneOverlapArr, inlineArr,
            compatAddedEpoch, compatStructureEpoch, ruleVer, circuitVer, adaptiveVer,
            prev.builtAtTick, state.lastMutationTick);
    }

    private static java.util.Set<TickingBlockEntity> collectNonBridgeLive(List<TickingBlockEntity> live) {
        java.util.Set<TickingBlockEntity> set =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>(16));
        for (int i = 0, n = live.size(); i < n; i++) {
            TickingBlockEntity t = live.get(i);
            if (t != null && !t.isRemoved() && !(t instanceof TickerBridge)) {
                set.add(t);
            }
        }
        return set;
    }

    @Nullable
    private static ResolvedEntry lookupResolvedEntry(
            TickingBlockEntity ticker, long waveId,
            @Nullable java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> fallbackCache) {
        if (ticker instanceof TickerBridge tb) {
            return tb.prts$cachedWaveId() == waveId ? (ResolvedEntry) tb.prts$cachedResolvedEntry() : null;
        }
        return fallbackCache != null ? fallbackCache.get(ticker) : null;
    }

    private record RecomposePlan(@Nullable ModTopologyWaveRuntime.PreparedWave prevWave,
                                 @Nullable boolean[] keep,
                                 List<ModTopologyWaveRuntime.WorkUnit> rebuildUnits) {
    }

    @Nullable
    private static RecomposePlan extractRecomposePlan(
            @Nullable ModTopologyWaveRuntime.PreparedWave prevWave,
            @Nullable List<ModTopologyWaveRuntime.WorkUnit> dirtyUnits,
            RegionTopology.MacroRegionSnapshot topoSnap, int macroCount,
            long dirtyRegionMask, @Nullable LongOpenHashSet dirtyUnknownChunks,
            LongOpenHashSet dirtyFootprintChunks, @Nullable java.util.Set<String> dirtyTopoKeys,
            long nextWaveId,
            @Nullable java.util.IdentityHashMap<TickingBlockEntity, ResolvedEntry> nextFallbackCache) {
        if (prevWave == null) {
            return (dirtyUnits == null || dirtyUnits.isEmpty())
                ? null : new RecomposePlan(null, null, dirtyUnits);
        }
        ModTopologyWaveRuntime.SuperIsland[] islands = prevWave.islands();
        int n = islands.length;
        boolean[] keep = new boolean[n];
        List<ModTopologyWaveRuntime.WorkUnit> rebuildUnits = dirtyUnits != null
            ? new ArrayList<>(dirtyUnits) : new ArrayList<>(8);
        for (int i = 0; i < n; i++) {
            ModTopologyWaveRuntime.SuperIsland isl = islands[i];
            boolean islandClean = true;
            var cit = isl.footprintChunks().iterator();
            while (cit.hasNext()) {
                long ck = cit.nextLong();
                int r = topoSnap.macroRegionOfChunkPos(ck);
                if (r >= 0 && r < macroCount) {
                    if ((dirtyRegionMask & (1L << r)) != 0L) {
                        islandClean = false;
                        break;
                    }
                } else if (dirtyUnknownChunks != null && dirtyUnknownChunks.contains(ck)) {
                    islandClean = false;
                    break;
                }
                if (dirtyFootprintChunks.contains(ck)) {
                    islandClean = false;
                    break;
                }
            }
            if (islandClean && dirtyTopoKeys != null) {
                List<ModTopologyWaveRuntime.WorkUnit> units = isl.units();
                for (int u = 0, un = units.size(); u < un; u++) {
                    String tk = units.get(u).topologyKey();
                    if (tk != null && dirtyTopoKeys.contains(tk)) {
                        islandClean = false;
                        break;
                    }
                }
            }
            if (islandClean) {
                List<ModTopologyWaveRuntime.WorkUnit> units = isl.units();
                for (int u = 0, un = units.size(); u < un; u++) {
                    Runnable act = units.get(u).action();
                    if (act instanceof TickerAction ta) {
                        ResolvedEntry re = lookupResolvedEntry(ta.ticker, nextWaveId, nextFallbackCache);
                        if (re == null || re.unit != units.get(u)) {
                            islandClean = false;
                            break;
                        }
                    }
                }
            }
            if (islandClean) {
                keep[i] = true;
            } else {
                // Any surviving clean unit that happened to share an island with a dirty chunk is
                // folded into rebuildUnits so no live ticker is ever dropped.
                List<ModTopologyWaveRuntime.WorkUnit> units = isl.units();
                for (int u = 0, un = units.size(); u < un; u++) {
                    Runnable act = units.get(u).action();
                    if (act instanceof TickerAction ta) {
                        ResolvedEntry re = lookupResolvedEntry(ta.ticker, nextWaveId, nextFallbackCache);
                        if (re != null && re.unit == units.get(u)) {
                            rebuildUnits.add(re.unit);
                        }
                    }
                }
            }
        }
        return new RecomposePlan(prevWave, keep, rebuildUnits);
    }

    @Nullable
    private static ModTopologyWaveRuntime.PreparedWave executeRecomposePlan(
            String worldId, RecomposePlan plan) {
        if (plan.prevWave == null) {
            return plan.rebuildUnits.isEmpty()
                ? null : ModTopologyWaveRuntime.prepareWave(worldId, plan.rebuildUnits);
        }
        return ModTopologyWaveRuntime.PreparedWave.recompose(
            worldId, plan.prevWave, plan.keep, plan.rebuildUnits);
    }

    static final class TickerAction implements Runnable {
        final TickingBlockEntity ticker;
        private final TickerBridge bridge;
        private final BlockEntity be;
        private final boolean isVanillaHopper;
        private final WorldGraphState state;
        private final long posLong;
        private final long expectedGen;
        private final AtomicLong chunkGenCounter;
        private volatile long verifiedChunkGen;
        private boolean removalNoted;

        TickerAction(TickingBlockEntity ticker, BlockEntity be, WorldGraphState state,
                     long posLong, long expectedEpoch, long expectedGen) {
            this.ticker = ticker;
            this.bridge = ticker instanceof TickerBridge tb ? tb : null;
            this.be = be;
            this.isVanillaHopper = be != null && be.getClass() == HopperBlockEntity.class;
            this.state = state;
            this.posLong = posLong;
            this.expectedGen = expectedGen;
            long ck = ChunkPos.asLong(BlockPos.getX(posLong) >> 4, BlockPos.getZ(posLong) >> 4);
            this.chunkGenCounter = state.chunkGenerationCounter(ck);
            long preChunkGen = this.chunkGenCounter.get();
            this.verifiedChunkGen = state.currentGeneration(posLong) == expectedGen
                ? preChunkGen : Long.MIN_VALUE;
        }

        @Override
        public void run() {
            long seq = state.activeBeWaveSeq;
            if (bridge != null && seq != 0L && bridge.prts$lastExecutedSeq() == seq) {
                return;
            }
            if (ticker.isRemoved() || (be != null && be.isRemoved())) {
                if (!removalNoted) {
                    removalNoted = true;
                    state.tickerRemovalObserved.set(true);
                }
                return;
            }
            long curChunkGen = chunkGenCounter.get();
            if (curChunkGen != verifiedChunkGen) {
                if (state.currentGeneration(posLong) != expectedGen) {
                    return;
                }
                verifiedChunkGen = curChunkGen;
            }
            if (isVanillaHopper && ModWaveScope.active()) {
                ServerLevel lvl = be.getLevel() instanceof ServerLevel sl ? sl : null;
                if (!canRunVanillaCompatBeInTopologyWave(lvl, be.getBlockPos(), be)) {
                    boolean deferred = ModWaveScope.deferOnActiveWorkerScope(() -> {
                        if (!ticker.isRemoved() && !be.isRemoved()
                                && (bridge == null || seq == 0L || bridge.prts$lastExecutedSeq() != seq)) {
                            PrtsPerfSampler.runTicker(be != null ? be.getLevel() : null, ticker);
                            if (bridge != null && seq != 0L) {
                                bridge.prts$setLastExecutedSeq(seq);
                            }
                        }
                    });
                    if (deferred) {
                        return;
                    }
                }
            }
            PrtsPerfSampler.runTicker(be != null ? be.getLevel() : null, ticker);
            if (bridge != null && seq != 0L) {
                bridge.prts$setLastExecutedSeq(seq);
            }
        }
    }

    static int executeRemainingCompatAfterDrain(ServerLevel level, CachedModWave built,
                                                long beWaveSeq,
                                                @Nullable List<Runnable> nonBridgeExecutedActions) {
        java.util.Set<TickingBlockEntity> fallbackExecutedTickers = null;
        if (nonBridgeExecutedActions != null && !nonBridgeExecutedActions.isEmpty()) {
            fallbackExecutedTickers = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<>(nonBridgeExecutedActions.size() * 2));
            for (int i = 0, n = nonBridgeExecutedActions.size(); i < n; i++) {
                Runnable action = nonBridgeExecutedActions.get(i);
                if (action instanceof TickerAction ta) {
                    fallbackExecutedTickers.add(ta.ticker);
                }
            }
        }
        int executed = 0;
        executed += runRemainingPreparedUnits(level, built.boundedWave, beWaveSeq, fallbackExecutedTickers, false);
        executed += runRemainingInlineArray(level, built.overlapInlineTickers, beWaveSeq, fallbackExecutedTickers);
        executed += runRemainingPreparedUnits(level, built.laneWave, beWaveSeq, fallbackExecutedTickers, true);
        executed += runRemainingInlineArray(level, built.laneOverlapInlineTickers, beWaveSeq, fallbackExecutedTickers);
        executed += runRemainingInlineArray(level, built.inlineTickers, beWaveSeq, fallbackExecutedTickers);
        return executed;
    }

    private static int runRemainingPreparedUnits(
            ServerLevel level,
            ModTopologyWaveRuntime.PreparedWave wave,
            long beWaveSeq,
            @Nullable java.util.Set<TickingBlockEntity> fallbackExecutedTickers,
            boolean isLaneWave) {
        if (wave == null) {
            return 0;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        int workers = pool != null ? Math.max(1, pool.count()) : 1;
        String worldId = level != null ? level.dimension().location().toString() : null;
        boolean[] activeMask = isLaneWave
            ? wave.selectActiveLaneIslands(worldId, beWaveSeq, RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY)
            : wave.selectActiveIslands(worldId, beWaveSeq, workers);
        ModTopologyWaveRuntime.SuperIsland[] islands = wave.islands();
        List<ModTopologyWaveRuntime.WorkUnit> remaining = new ArrayList<>(wave.totalUnits());
        for (int i = 0; i < islands.length; i++) {
            if (activeMask != null && !activeMask[i]) {
                continue;
            }
            List<ModTopologyWaveRuntime.WorkUnit> units = islands[i].units();
            for (int j = 0, un = units.size(); j < un; j++) {
                ModTopologyWaveRuntime.WorkUnit u = units.get(j);
                if (u.action() instanceof TickerAction ta) {
                    if (ta.ticker.isRemoved()) {
                        continue;
                    }
                    if (ta.ticker instanceof TickerBridge tb && beWaveSeq != 0L
                            && tb.prts$lastExecutedSeq() == beWaveSeq) {
                        continue;
                    }
                    if (fallbackExecutedTickers != null && fallbackExecutedTickers.contains(ta.ticker)) {
                        continue;
                    }
                }
                remaining.add(u);
            }
        }
        if (remaining.isEmpty()) {
            return 0;
        }
        if (remaining.size() >= 8) {
            ModTopologyWaveRuntime.runWave(level, ModDomain.Kind.BLOCK_ENTITY, remaining);
        } else {
            for (int i = 0, n = remaining.size(); i < n; i++) {
                remaining.get(i).action().run();
            }
        }
        return remaining.size();
    }

    private static long hostBudgetTickSeq(@Nullable ServerLevel level, long beWaveSeq) {
        return level != null && level.getServer() != null
            ? level.getServer().getTickCount() : beWaveSeq;
    }

    private static int runRemainingInlineArray(
            @Nullable ServerLevel level,
            TickingBlockEntity[] tickers, long beWaveSeq,
            @Nullable java.util.Set<TickingBlockEntity> fallbackExecutedTickers) {
        if (tickers == null) {
            return 0;
        }
        String worldId = level != null ? level.dimension().location().toString() : null;
        WorldGraphState state = level != null ? worldState(level) : null;
        boolean hostBudget = worldId != null && RegionBudgetScheduler.isGlobalPressureLatched(worldId);
        long hostTickSeq = hostBudgetTickSeq(level, beWaveSeq);
        int executed = 0;
        for (int i = 0; i < tickers.length; i++) {
            TickingBlockEntity ticker = tickers[i];
            if (ticker == null) {
                continue;
            }
            if (ticker.isRemoved()) {
                tickers[i] = null;
                if (state != null) {
                    state.tickerRemovalObserved.set(true);
                }
                continue;
            }
            if (shouldRunInlineTicker(ticker, beWaveSeq)
                && (fallbackExecutedTickers == null || !fallbackExecutedTickers.contains(ticker))) {
                if (runHostInlineTickerWithBudget(worldId, hostBudget, ticker, beWaveSeq, hostTickSeq)) {
                    executed++;
                }
            }
        }
        return executed;
    }

    private static boolean runHostInlineTickerWithBudget(@Nullable String worldId, boolean hostBudget,
                                                         TickingBlockEntity ticker, long beWaveSeq,
                                                         long hostTickSeq) {
        if (!hostBudget || worldId == null) {
            PrtsPerfSampler.runTicker(worldId, ticker);
            if (ticker instanceof TickerBridge tb && beWaveSeq != 0L) {
                tb.prts$setLastExecutedSeq(beWaveSeq);
            }
            return true;
        }
        BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
        if (isExemptHostMainBe(be)) {
            PrtsPerfSampler.runTicker(worldId, ticker);
            if (ticker instanceof TickerBridge tb && beWaveSeq != 0L) {
                tb.prts$setLastExecutedSeq(beWaveSeq);
            }
            return true;
        }
        BlockPos pos = ticker.getPos();
        long sectorKey = RegionBudgetScheduler.sectorKeyOfChunk(
            ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
        String label = be.getClass().getSimpleName();
        if (!RegionBudgetScheduler.tryAdmitHostMainUnit(worldId, hostTickSeq, sectorKey, label)) {
            return false;
        }
        long t0 = System.nanoTime();
        try {
            PrtsPerfSampler.runTicker(worldId, ticker);
            if (ticker instanceof TickerBridge tb && beWaveSeq != 0L) {
                tb.prts$setLastExecutedSeq(beWaveSeq);
            }
        } finally {
            RegionBudgetScheduler.recordHostMainUnitElapsed(
                worldId, hostTickSeq, sectorKey, label, System.nanoTime() - t0);
        }
        return true;
    }

    private static boolean shouldRunInlineTicker(TickingBlockEntity ticker, long beWaveSeq) {
        if (!(ticker instanceof TickerBridge tb)) {
            return true;
        }
        return tb.prts$liveCompatSeq() == beWaveSeq && tb.prts$lastExecutedSeq() != beWaveSeq;
    }

    /** Computes minimal chunk seeds for one block entity: interior radius-0 BEs claim only their
     * own chunk, while chunk-border BEs (x&15 or z&15 at 0/15) additionally seed only the
     * adjacent chunk(s) across the touched border so disjoint lines stay in separate islands. */
    static long[] buildBlockEntitySeedChunks(BlockPos pos, int radius) {
        int cx = pos.getX() >> 4;
        int cz = pos.getZ() >> 4;
        long own = ChunkPos.asLong(cx, cz);
        if (radius > 0) {
            return new long[]{own};
        }
        int lx = pos.getX() & 15;
        int lz = pos.getZ() & 15;
        int dx = lx == 0 ? -1 : (lx == 15 ? 1 : 0);
        int dz = lz == 0 ? -1 : (lz == 15 ? 1 : 0);
        if (dx == 0 && dz == 0) {
            return new long[]{own};
        }
        if (dx != 0 && dz != 0) {
            return new long[]{
                own,
                ChunkPos.asLong(cx + dx, cz),
                ChunkPos.asLong(cx, cz + dz),
                ChunkPos.asLong(cx + dx, cz + dz)
            };
        }
        return new long[]{own, ChunkPos.asLong(cx + dx, cz + dz)};
    }

    static int executeCachedModWave(ServerLevel level, CachedModWave wave,
                                    RegionTickDagRuntime.PreLaunchedBeDag preLaunchedDag,
                                    long beWaveSeq) {
        return executeCachedModWave(level, wave, preLaunchedDag, beWaveSeq, false);
    }

    static int executeCachedModWave(ServerLevel level, CachedModWave wave,
                                    RegionTickDagRuntime.PreLaunchedBeDag preLaunchedDag,
                                    long beWaveSeq, boolean overlapAlreadyRan) {
        boolean laneAlreadyRan = false;
        int executedCount = 0;
        String worldId = level != null ? level.dimension().location().toString() : null;
        if (wave.boundedWave != null) {
            TickingBlockEntity[] overlap = overlapAlreadyRan ? null : wave.overlapInlineTickers;
            int[] overlapCountRef = new int[1];
            Runnable hostOverlap = overlap == null ? null
                : () -> overlapCountRef[0] = runOverlapInlineTickers(level, overlap, beWaveSeq);
            if (preLaunchedDag != null) {
                laneAlreadyRan = preLaunchedDag.laneWaveExecuted();
                preLaunchedDag.finishRemainingOnHost(level, hostOverlap);
                executedCount += preLaunchedDag.executedBoundedUnits()
                    + preLaunchedDag.executedLaneUnits() + overlapCountRef[0];
            } else {
                WorkerPool pool = SharedRuntime.shared().pool();
                int workers = pool != null ? Math.max(1, pool.count()) : 1;
                boolean[] activeMask = wave.boundedWave.selectActiveIslands(worldId, beWaveSeq, workers);
                executedCount += wave.boundedWave.executedUnitCount(activeMask);
                if (wave.laneWave != null) {
                    boolean[] laneMask = wave.laneWave.selectActiveLaneIslands(
                        worldId, beWaveSeq, RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY);
                    ModTopologyWaveRuntime.ActiveWave unified =
                        pool != null && pool.accepting() && pool.count() > 1
                            ? ModTopologyWaveRuntime.launchUnifiedWavesAsync(
                                pool, level, ModDomain.Kind.BLOCK_ENTITY, wave.boundedWave, wave.laneWave,
                                true, activeMask, laneMask, beWaveSeq)
                            : null;
                    if (unified != null) {
                        laneAlreadyRan = true;
                        executedCount += wave.laneWave.executedUnitCount(laneMask);
                        try {
                            if (hostOverlap != null) {
                                hostOverlap.run();
                            }
                        } finally {
                            unified.awaitAndFinishOnHost();
                        }
                    } else {
                        ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.BLOCK_ENTITY,
                            wave.boundedWave, hostOverlap, activeMask, beWaveSeq);
                    }
                } else {
                    ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.BLOCK_ENTITY,
                        wave.boundedWave, hostOverlap, activeMask, beWaveSeq);
                }
                executedCount += overlapCountRef[0];
            }
            if (overlapAlreadyRan && wave.overlapInlineTickers != null) {
                executedCount += wave.overlapInlineTickers.length;
            }
        } else if (!overlapAlreadyRan && wave.overlapInlineTickers != null) {
            executedCount += runOverlapInlineTickers(level, wave.overlapInlineTickers, beWaveSeq);
        }
        if (wave.laneWave != null && !laneAlreadyRan) {
            TickingBlockEntity[] laneOverlap = wave.laneOverlapInlineTickers;
            int[] laneOverlapCountRef = new int[1];
            Runnable hostLaneOverlap = laneOverlap == null ? null
                : () -> laneOverlapCountRef[0] = runOverlapInlineTickers(level, laneOverlap, beWaveSeq);
            boolean[] laneMask = wave.laneWave.selectActiveLaneIslands(
                worldId, beWaveSeq, RegionBudgetScheduler.DOMAIN_BLOCK_ENTITY);
            ModTopologyWaveRuntime.runPreparedWave(level, ModDomain.Kind.BLOCK_ENTITY,
                wave.laneWave, hostLaneOverlap, laneMask, beWaveSeq);
            executedCount += wave.laneWave.executedUnitCount(laneMask) + laneOverlapCountRef[0];
        } else {
            if (wave.laneOverlapInlineTickers != null) {
                executedCount += runOverlapInlineTickers(level, wave.laneOverlapInlineTickers, beWaveSeq);
            }
        }
        TickingBlockEntity[] inline = wave.inlineTickers;
        if (inline != null) {
            WorldGraphState inlineState = level != null ? worldState(level) : null;
            boolean hostBudget = worldId != null && RegionBudgetScheduler.isGlobalPressureLatched(worldId);
            long hostTickSeq = hostBudgetTickSeq(level, beWaveSeq);
            for (int i = 0; i < inline.length; i++) {
                TickingBlockEntity ticker = inline[i];
                if (ticker == null) {
                    continue;
                }
                if (ticker.isRemoved()) {
                    inline[i] = null;
                    if (inlineState != null) {
                        inlineState.tickerRemovalObserved.set(true);
                    }
                    continue;
                }
                if (shouldRunInlineTicker(ticker, beWaveSeq)) {
                    if (runHostInlineTickerWithBudget(worldId, hostBudget, ticker, beWaveSeq, hostTickSeq)) {
                        executedCount++;
                    }
                }
            }
        }
        return executedCount;
    }

    static void executeDeltaNewTickers(ServerLevel level, WorldGraphState state, String worldId,
                                       List<TickingBlockEntity> deltaNew, long expectedEpoch,
                                       long beWaveSeq) {
        List<ModTopologyWaveRuntime.WorkUnit> parallelDelta = null;
        List<TickingBlockEntity> serialDelta = null;
        Long2LongOpenHashMap deviceComponents = null;
        for (int i = 0, n = deltaNew.size(); i < n; i++) {
            TickingBlockEntity ticker = deltaNew.get(i);
            if (ticker == null) {
                continue;
            }
            if (ticker.isRemoved()) {
                state.tickerRemovalObserved.set(true);
                continue;
            }
            if (ticker instanceof TickerBridge tb && beWaveSeq != 0L
                    && tb.prts$lastExecutedSeq() == beWaveSeq) {
                continue;
            }
            BlockEntity be = ticker instanceof TickerBridge tb ? tb.prts$blockEntity() : null;
            BlockPos pos = ticker.getPos();
            if (isHostOnlyVanillaCompatBe(level, pos, be)) {
                if (serialDelta == null) {
                    serialDelta = new ArrayList<>(4);
                }
                serialDelta.add(ticker);
                continue;
            }
            long posLong = pos.asLong();
            long spatialComp = Long.MIN_VALUE;
            if (state.containsDeviceNode(posLong)) {
                if (deviceComponents == null) {
                    deviceComponents = state.components();
                }
                spatialComp = deviceComponents.get(posLong);
            }
            ModTopologyRuleRegistry.Resolution res = ModTopologyRuleRegistry.resolve(
                be, worldId, pos, spatialComp, ModDomain.Kind.BLOCK_ENTITY);
            if (!res.tier().allowsParallelWave()) {
                if (serialDelta == null) {
                    serialDelta = new ArrayList<>(4);
                }
                serialDelta.add(ticker);
                continue;
            }
            long expectedGen = state.currentGeneration(posLong);
            long[] seedChunk = buildBlockEntitySeedChunks(pos, res.footprintRadius());
            ModTopologyWaveRuntime.WorkUnit unit = new ModTopologyWaveRuntime.WorkUnit(
                worldId, res.circuitKey(), ModDomain.Kind.BLOCK_ENTITY, res.tier(),
                res.topologyKey(), res.processMutexKey(), seedChunk, res.footprintRadius(),
                pos.getY() >> 4,
                new TickerAction(ticker, be, state, posLong, expectedEpoch, expectedGen));
            if (parallelDelta == null) {
                parallelDelta = new ArrayList<>(Math.min(n, 16));
            }
            parallelDelta.add(unit);
        }
        if (parallelDelta != null && !parallelDelta.isEmpty()) {
            if (parallelDelta.size() >= 8 && level != null) {
                ModTopologyWaveRuntime.runWave(level, ModDomain.Kind.BLOCK_ENTITY, parallelDelta);
            } else {
                for (int i = 0, pn = parallelDelta.size(); i < pn; i++) {
                    parallelDelta.get(i).action().run();
                }
            }
        }
        if (serialDelta != null) {
            for (int i = 0, sn = serialDelta.size(); i < sn; i++) {
                TickingBlockEntity ticker = serialDelta.get(i);
                if (!ticker.isRemoved()
                    && (!(ticker instanceof TickerBridge tb) || beWaveSeq == 0L
                        || tb.prts$lastExecutedSeq() != beWaveSeq)) {
                    PrtsPerfSampler.runTicker(worldId, ticker);
                    if (ticker instanceof TickerBridge tb && beWaveSeq != 0L) {
                        tb.prts$setLastExecutedSeq(beWaveSeq);
                    }
                }
            }
        }
    }

    private static int runOverlapInlineTickers(@Nullable ServerLevel level,
                                               TickingBlockEntity[] overlap, long beWaveSeq) {
        String worldId = level != null ? level.dimension().location().toString() : null;
        WorldGraphState state = level != null ? worldState(level) : null;
        boolean hostBudget = worldId != null && RegionBudgetScheduler.isGlobalPressureLatched(worldId);
        long hostTickSeq = hostBudgetTickSeq(level, beWaveSeq);
        int executed = 0;
        for (int i = 0; i < overlap.length; i++) {
            TickingBlockEntity ticker = overlap[i];
            if (ticker != null) {
                if (ticker.isRemoved()) {
                    overlap[i] = null;
                    if (state != null) {
                        state.tickerRemovalObserved.set(true);
                    }
                } else if (shouldRunInlineTicker(ticker, beWaveSeq)) {
                    if (runHostInlineTickerWithBudget(worldId, hostBudget, ticker, beWaveSeq, hostTickSeq)) {
                        executed++;
                    }
                }
            }
            if ((i & 7) == 7) {
                ModTopologyWaveRuntime.pumpCooperativeHostOnce();
            }
        }
        return executed;
    }

    private static boolean runComponentOnWorker(ServerLevel level, String worldId, WorldGraphState state,
                                                long expectedEpoch, List<Entry> group, Scope scope,
                                                List<TickingBlockEntity> retries) {
        WorkerPool.PrtsWorkerThread wt = Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
        Scope priorScope = bind(scope);
        boolean priorChunkDemand = wt != null && wt.chunkDemandActive;
        long seedKey = group.get(0).posLong();
        boolean hadRetry = false;
        OwnerUnitPermit.enter(worldId);
        OwnerUnitPermit.bindLease("be-component:" + seedKey);
        OwnerBodyMarker.enter();
        if (wt != null) {
            wt.chunkDemandActive = true;
        }
        OwnerRandomContext.enter(level, "be", seedKey);
        try {
            for (int i = 0, n = group.size(); i < n; i++) {
                Entry entry = group.get(i);
                boolean removed = entry.ticker().isRemoved() || entry.blockEntity().isRemoved();
                if (removed) {
                    state.tickerRemovalObserved.set(true);
                    STALE_IDENTITY_REFUSED.incrementAndGet();
                    continue;
                }
                if (state.mutationEpoch.get() != expectedEpoch
                        && state.currentGeneration(entry.posLong()) != entry.expectedGeneration()) {
                    STALE_IDENTITY_REFUSED.incrementAndGet();
                    continue;
                }
                try {
                    PrtsPerfSampler.runTicker(level, entry.ticker());
                } catch (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand.ColdChunkPendingSignal ignored) {
                    // Cold chunk read deferred without blocking host; do not demote or retry on host.
                } catch (Throwable fault) {
                    if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                            .unwrapColdChunkPending(fault) != null) {
                        continue;
                    }
                    hadRetry = true;
                    Class<?> beCls = entry.blockEntity().getClass();
                    if (ModCircuitBreaker.isSevereConcurrentFault(fault)
                            || recordNonSevereBeFaultAndShouldDemote(beCls, level.getGameTime())) {
                        DEMOTED_CLASSES.add(beCls);
                        CIRCUIT_BREAKER_DEMOTIONS.incrementAndGet();
                    }
                    synchronized (retries) {
                        retries.add(entry.ticker());
                    }
                }
            }
        } finally {
            io.izzel.arclight.common.mod.util.ArclightCaptures.resetCurrentWorkerFrame();
            OwnerRandomContext.exit();
            if (wt != null) {
                wt.chunkDemandActive = priorChunkDemand;
                wt.clearChunkCache();
            }
            OwnerBodyMarker.exit();
            OwnerUnitPermit.exit();
            unbind(priorScope);
        }
        return hadRetry;
    }

    private static boolean recordNonSevereBeFaultAndShouldDemote(Class<?> beCls, long tick) {
        NonSevereBeFaultStreak streak = NON_SEVERE_BE_FAULTS.computeIfAbsent(beCls,
            ignored -> new NonSevereBeFaultStreak());
        synchronized (streak) {
            if (streak.windowStartTick == Long.MIN_VALUE || tick - streak.windowStartTick > 100L) {
                streak.windowStartTick = tick;
                streak.count = 1;
            } else {
                streak.count++;
            }
            if (streak.count >= 3) {
                streak.windowStartTick = Long.MIN_VALUE;
                streak.count = 0;
                return true;
            }
            return false;
        }
    }

    private static boolean hasNearbyAlivePlayerFast(BlockPos pos, int range,
                                                    double[] px, double[] py, double[] pz, int count) {
        if (count == 0) {
            return false;
        }
        if (range < 0) {
            return true;
        }
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        double rangeSq = (double) range * (double) range;
        for (int i = 0; i < count; i++) {
            double dx = px[i] - x;
            double dx2 = dx * dx;
            if (dx2 >= rangeSq) {
                continue;
            }
            double dz = pz[i] - z;
            double d2 = dx2 + dz * dz;
            if (d2 >= rangeSq) {
                continue;
            }
            double dy = py[i] - y;
            if (d2 + dy * dy < rangeSq) {
                return true;
            }
        }
        return false;
    }

    private static WorldGraphState worldState(ServerLevel level) {
        String id = level.dimension().location().toString();
        return WORLDS.computeIfAbsent(id, WorldGraphState::new);
    }

    private static int find(int[] parent, int x) {
        while (parent[x] != x) {
            parent[x] = parent[parent[x]];
            x = parent[x];
        }
        return x;
    }

    private static void union(int[] parent, int a, int b) {
        int ra = find(parent, a);
        int rb = find(parent, b);
        if (ra != rb) {
            parent[rb] = ra;
        }
    }

    private static Scope bind(Scope scope) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            Scope prior = (Scope) wt.beParallelScope;
            wt.beParallelScope = scope;
            return prior;
        }
        Scope prior = FALLBACK_SCOPE.get();
        if (prior == null) {
            NON_WORKER_SCOPES.incrementAndGet();
        }
        FALLBACK_SCOPE.set(scope);
        return prior;
    }

    private static void unbind(Scope prior) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.beParallelScope = prior;
            return;
        }
        if (prior == null) {
            Scope old = FALLBACK_SCOPE.get();
            FALLBACK_SCOPE.remove();
            if (old != null) {
                NON_WORKER_SCOPES.decrementAndGet();
            }
        } else {
            FALLBACK_SCOPE.set(prior);
        }
    }

    /** Exposes the world's live IncrementalGraphEngine for verification and metrics. */
    public static IncrementalGraphEngine deviceGraphFor(ServerLevel level) {
        return worldState(level).graph;
    }

    public static long parallelWaves() {
        return PARALLEL_WAVES.get();
    }

    public static long parallelComponents() {
        return PARALLEL_COMPONENTS.get();
    }

    public static long parallelBlockEntitiesExecuted() {
        return PARALLEL_BES_EXECUTED.get();
    }

    public static long compatBlockEntitiesExecuted() {
        return COMPAT_BES_EXECUTED.get();
    }

    public static long staleIdentityRefused() {
        return STALE_IDENTITY_REFUSED.get();
    }

    public static long circuitBreakerDemotions() {
        return CIRCUIT_BREAKER_DEMOTIONS.get();
    }

    public static long incrementalCacheRebuilds() {
        return INCREMENTAL_CACHE_REBUILDS.get();
    }

    public static long incrementalUnitsReused() {
        return INCREMENTAL_UNITS_REUSED.get();
    }

    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
            RegionTopologyWiring.evictWorld(worldId);
            RegionBudgetScheduler.evictWorld(worldId);
        }
    }
}
