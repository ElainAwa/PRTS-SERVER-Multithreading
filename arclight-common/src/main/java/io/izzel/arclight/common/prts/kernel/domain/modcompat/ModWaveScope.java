/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.redstone.CollectingNeighborUpdater;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Worker execution scope for phase B/C mod compatibility waves. Grants direct native writes inside
 * an island's exclusive chunk footprint, supports lock-free CAS claiming of unowned chunks with
 * automatic footprint expansion, and fails closed without blocking or replaying on true cross-island
 * write conflicts. */
public final class ModWaveScope {

    /** Bridge implemented by the CollectingNeighborUpdater mixin to mark worker-local instances. */
    public interface WorkerNeighborUpdaterBridge {
        void prts$markWorkerLocal();
    }

    /** Controlled fail-closed exception raised when a mod island attempts to write a chunk actively
     * owned by another concurrent island in the same wave. */
    public static final class CrossIslandWriteException extends RuntimeException
        implements io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps.ControlledSignal {
        private final String worldId;
        private final long chunkKey;
        private final int requesterIsland;
        private final int ownerIsland;

        public CrossIslandWriteException(String worldId, long chunkKey,
                                         int requesterIsland, int ownerIsland) {
            super("Cross-island mod write refused in " + worldId
                + " at chunk (" + ChunkPos.getX(chunkKey) + "," + ChunkPos.getZ(chunkKey)
                + "): island " + requesterIsland + " collided with island " + ownerIsland);
            this.worldId = worldId;
            this.chunkKey = chunkKey;
            this.requesterIsland = requesterIsland;
            this.ownerIsland = ownerIsland;
        }

        public String worldId() {
            return worldId;
        }

        public long chunkKey() {
            return chunkKey;
        }

        public int requesterIsland() {
            return requesterIsland;
        }

        public int ownerIsland() {
            return ownerIsland;
        }

        @Override
        public Throwable fillInStackTrace() {
            return this;
        }
    }

    /** Recursively unwraps a {@link CrossIslandWriteException} from {@link net.minecraft.ReportedException},
     * cause chains, and suppressed exceptions with a bounded depth limit. */
    public static CrossIslandWriteException unwrapCrossIslandWrite(Throwable thrown) {
        return unwrapCrossIslandWrite(thrown, 0);
    }

    private static CrossIslandWriteException unwrapCrossIslandWrite(Throwable thrown, int depth) {
        if (thrown == null || depth > 8) {
            return null;
        }
        if (thrown instanceof CrossIslandWriteException cross) {
            return cross;
        }
        if (thrown instanceof net.minecraft.ReportedException re && re.getReport() != null) {
            Throwable reported = re.getReport().getException();
            if (reported != null && reported != thrown) {
                CrossIslandWriteException found = unwrapCrossIslandWrite(reported, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        Throwable cause = thrown.getCause();
        if (cause != null && cause != thrown) {
            CrossIslandWriteException found = unwrapCrossIslandWrite(cause, depth + 1);
            if (found != null) {
                return found;
            }
        }
        Throwable[] suppressed = thrown.getSuppressed();
        if (suppressed != null) {
            for (int i = 0; i < suppressed.length; i++) {
                Throwable s = suppressed[i];
                if (s != null && s != thrown) {
                    CrossIslandWriteException found = unwrapCrossIslandWrite(s, depth + 1);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    /** Wave-wide chunk ownership table shared across every island executing in one wave. */
    public static final class WaveClaimBoard {
        /** Sentinel stored in declared-owner maps when a boundary chunk is shared by two or more
         * conflict-ordered islands in the wave DAG; any third island fails closed on write. */
        public static final int MULTI_OWNER = -2;

        private final String worldId;
        private final Long2IntOpenHashMap declaredOwner;
        private final Long2IntOpenHashMap secondaryDeclaredOwner;
        private final int secondaryIdOffset;
        private volatile ConcurrentHashMap<Long, Integer> dynamicClaims;

        public WaveClaimBoard(String worldId, Long2IntOpenHashMap declaredOwner) {
            this(worldId, declaredOwner, null, 0);
        }

        public WaveClaimBoard(String worldId, Long2IntOpenHashMap declaredOwner,
                              Long2IntOpenHashMap secondaryDeclaredOwner, int secondaryIdOffset) {
            this.worldId = worldId;
            this.declaredOwner = declaredOwner;
            this.secondaryDeclaredOwner = secondaryDeclaredOwner;
            this.secondaryIdOffset = secondaryIdOffset;
        }

        /** Attempts to authorize island {@code islandId} to write {@code chunkKey}. Returns the
         * owning island id ({@code islandId} on success; another island id or {@link #MULTI_OWNER}
         * on conflict without allowing dynamic claims to steal declared boundary chunks). */
        int tryAuthorize(int islandId, long chunkKey) {
            int declared = declaredOwner != null ? declaredOwner.getOrDefault(chunkKey, -1) : -1;
            if (declared != -1) {
                return declared;
            }
            if (secondaryDeclaredOwner != null) {
                int sec = secondaryDeclaredOwner.getOrDefault(chunkKey, -1);
                if (sec != -1) {
                    return sec == MULTI_OWNER ? MULTI_OWNER : (secondaryIdOffset + sec);
                }
            }
            ConcurrentHashMap<Long, Integer> claims = dynamicClaims;
            if (claims == null) {
                synchronized (this) {
                    claims = dynamicClaims;
                    if (claims == null) {
                        claims = new ConcurrentHashMap<>(16);
                        dynamicClaims = claims;
                    }
                }
            }
            Integer existing = claims.putIfAbsent(chunkKey, islandId);
            if (existing == null) {
                ModCircuitBreaker.noteDynamicClaim();
                return islandId;
            }
            return existing;
        }

        public String worldId() {
            return worldId;
        }

        boolean isDeclaredOwnedBy(int islandId, long chunkKey) {
            if (declaredOwner != null && declaredOwner.getOrDefault(chunkKey, -1) == islandId) {
                return true;
            }
            if (secondaryDeclaredOwner != null) {
                int sec = secondaryDeclaredOwner.getOrDefault(chunkKey, -1);
                return sec >= 0 && (sec + secondaryIdOffset) == islandId;
            }
            return false;
        }
    }

    private static final AtomicInteger NON_WORKER_SCOPES = new AtomicInteger();
    private static final ThreadLocal<ModWaveScope> FALLBACK_SCOPE = new ThreadLocal<>();

    private final ServerLevel level;
    private final String worldId;
    private final int islandId;
    private final String footprintKey;
    private String activeFootprintKey;
    private final String circuitGroup;
    private String activeCircuitGroup;
    private ModTopologyWaveRuntime.WorkUnit activeUnit;
    private final ModDomain.Kind domain;
    private final ModDomain.Tier tier;
    private final long gameTime;
    private final LongOpenHashSet ownedChunks;
    private final LongOpenHashSet parentOwnedChunks;
    private final boolean strictShardScope;
    private LongOpenHashSet extraOwnedChunks;
    private final WaveClaimBoard claimBoard;
    private List<Runnable> committedWorldSyncActions;
    private List<Runnable> deferredPostActions;
    private int committedPostActionCount;
    private LongOpenHashSet deferredComparatorKeys;
    private List<BlockPos> deferredComparatorPositions;
    private List<Block> deferredComparatorBlocks;
    private int committedComparatorCount;
    private CollectingNeighborUpdater localNeighborUpdater;

    public ModWaveScope(ServerLevel level, String worldId, int islandId, String footprintKey,
                        String circuitGroup, ModDomain.Kind domain, ModDomain.Tier tier,
                        long gameTime, LongOpenHashSet ownedChunks, WaveClaimBoard claimBoard) {
        this(level, worldId, islandId, footprintKey, circuitGroup, domain, tier, gameTime,
            ownedChunks, null, claimBoard, false);
    }

    private ModWaveScope(ServerLevel level, String worldId, int islandId, String footprintKey,
                         String circuitGroup, ModDomain.Kind domain, ModDomain.Tier tier,
                         long gameTime, LongOpenHashSet ownedChunks, LongOpenHashSet parentOwnedChunks,
                         WaveClaimBoard claimBoard, boolean strictShardScope) {
        this.level = level;
        this.worldId = worldId;
        this.islandId = islandId;
        this.footprintKey = footprintKey;
        this.circuitGroup = circuitGroup;
        this.domain = domain;
        this.tier = tier;
        this.gameTime = gameTime;
        this.ownedChunks = ownedChunks;
        this.parentOwnedChunks = parentOwnedChunks;
        this.claimBoard = claimBoard;
        this.strictShardScope = strictShardScope;
    }

    /** Returns the active mod wave scope on the calling thread, or null outside phase B/C waves. */
    public static ModWaveScope current() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return (ModWaveScope) wt.modWaveScope;
        }
        if (NON_WORKER_SCOPES.get() == 0) {
            return null;
        }
        return FALLBACK_SCOPE.get();
    }

    /** Whether the calling thread is inside a phase B/C mod compatibility wave. */
    public static boolean active() {
        return current() != null;
    }

    /** Binds {@code scope} to the calling thread and returns the previous scope for nesting safety. */
    public static ModWaveScope enter(ModWaveScope scope) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            ModWaveScope prev = (ModWaveScope) wt.modWaveScope;
            wt.modWaveScope = scope;
            return prev;
        }
        ModWaveScope prev = FALLBACK_SCOPE.get();
        if (prev == null && scope != null) {
            NON_WORKER_SCOPES.incrementAndGet();
        }
        FALLBACK_SCOPE.set(scope);
        return prev;
    }

    /** Restores the previous thread scope after an island finishes. */
    public static void exit(ModWaveScope previous) {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.modWaveScope = previous;
            return;
        }
        ModWaveScope cur = FALLBACK_SCOPE.get();
        if (previous == null) {
            FALLBACK_SCOPE.remove();
            if (cur != null) {
                NON_WORKER_SCOPES.decrementAndGet();
            }
        } else {
            FALLBACK_SCOPE.set(previous);
        }
    }

    /** Sets the currently executing work unit so footprint and circuit keys resolve lazily on conflict. */
    public void setActiveUnit(ModTopologyWaveRuntime.WorkUnit unit) {
        this.activeUnit = unit;
    }

    /** Sets the per-unit topology key currently executing inside this scope so adaptive
     * footprint expansion attributes remote writes to the exact colliding unit. */
    public void setActiveFootprintKey(String key) {
        this.activeFootprintKey = key;
    }

    /** Sets the per-unit circuit group currently executing inside this scope so cross-island
     * conflicts in coalesced micro-islands blame only the offending unit's class. */
    public void setActiveCircuitGroup(String group) {
        this.activeCircuitGroup = group;
    }

    private String effectiveFootprintKey() {
        if (activeFootprintKey != null && !activeFootprintKey.isEmpty()) {
            return activeFootprintKey;
        }
        if (activeUnit != null) {
            String key = ModTopologyWaveRuntime.adaptiveKeyOf(activeUnit);
            if (key != null && !key.isEmpty()) {
                return key;
            }
        }
        return footprintKey;
    }

    private String effectiveCircuitGroup() {
        if (activeCircuitGroup != null && !activeCircuitGroup.isEmpty()) {
            return activeCircuitGroup;
        }
        if (activeUnit != null) {
            String cg = activeUnit.circuitGroup();
            if (cg != null && !cg.isEmpty()) {
                return cg;
            }
        }
        return circuitGroup;
    }

    private boolean isIntraIslandSubShardChunk(long chunkKey) {
        if (!strictShardScope) {
            return false;
        }
        if (parentOwnedChunks != null && parentOwnedChunks.contains(chunkKey)) {
            return true;
        }
        return claimBoard != null && claimBoard.isDeclaredOwnedBy(islandId, chunkKey);
    }

    /** Non-throwing variant of {@link #authorizeWrite(Level, BlockPos)}: claims unowned chunks
     * lock-free and records cross-island or cross-shard chunks in {@link AdaptiveFootprintRegistry}
     * before returning {@code false} without authorizing concurrent writes into sibling shards. */
    public boolean tryAuthorizeWrite(Level target, BlockPos pos) {
        if (target != this.level || pos == null) {
            return false;
        }
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if ((ownedChunks != null && ownedChunks.contains(chunkKey))
            || (extraOwnedChunks != null && extraOwnedChunks.contains(chunkKey))) {
            return true;
        }
        String recordKey = effectiveFootprintKey();
        if (isIntraIslandSubShardChunk(chunkKey)) {
            AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
            return false;
        }
        if (claimBoard == null) {
            return false;
        }
        int winner = claimBoard.tryAuthorize(islandId, chunkKey);
        if (winner == islandId) {
            if (extraOwnedChunks == null) {
                extraOwnedChunks = new LongOpenHashSet(4);
            }
            extraOwnedChunks.add(chunkKey);
            AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
            return true;
        }
        AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
        return false;
    }

    /** Fails closed when a write collides with a chunk held by a sibling island or sub-shard. */
    public CrossIslandWriteException failClosedCrossIslandWrite(BlockPos pos) {
        long chunkKey = pos != null ? ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4) : 0L;
        AdaptiveFootprintRegistry.recordChunk(worldId, effectiveFootprintKey(), chunkKey);
        boolean intraIslandSubShard = isIntraIslandSubShardChunk(chunkKey);
        int owner = intraIslandSubShard ? islandId
            : (claimBoard != null ? claimBoard.tryAuthorize(islandId, chunkKey) : -1);
        if (!intraIslandSubShard) {
            ModCircuitBreaker.recordCrossIslandConflict(effectiveCircuitGroup(), domain, tier, gameTime);
        }
        rollbackUncommittedDeferredActions();
        return new CrossIslandWriteException(worldId, chunkKey, islandId, owner);
    }

    /** Records the current deferred post-action and comparator watermarks after a unit succeeds. */
    public void markUnitCommitted() {
        this.committedPostActionCount = deferredPostActions == null ? 0 : deferredPostActions.size();
        this.committedComparatorCount = deferredComparatorPositions == null ? 0 : deferredComparatorPositions.size();
    }

    /** Discards only uncommitted deferred post-actions and comparator updates queued by the
     * currently failing unit, preserving previously committed units and world-sync actions. */
    public void rollbackUncommittedDeferredActions() {
        if (deferredPostActions != null && deferredPostActions.size() > committedPostActionCount) {
            deferredPostActions.subList(committedPostActionCount, deferredPostActions.size()).clear();
        }
        if (deferredComparatorPositions != null && deferredComparatorPositions.size() > committedComparatorCount) {
            for (int i = deferredComparatorPositions.size() - 1; i >= committedComparatorCount; i--) {
                BlockPos removed = deferredComparatorPositions.remove(i);
                deferredComparatorBlocks.remove(i);
                if (deferredComparatorKeys != null) {
                    deferredComparatorKeys.remove(removed.asLong());
                }
            }
        }
    }

    /** Discards deferred post-actions and comparator updates while preserving committed world-sync actions. */
    public void clearDeferredActions() {
        if (deferredPostActions != null) {
            deferredPostActions.clear();
        }
        committedPostActionCount = 0;
        if (deferredComparatorPositions != null) {
            deferredComparatorPositions.clear();
        }
        if (deferredComparatorBlocks != null) {
            deferredComparatorBlocks.clear();
        }
        if (deferredComparatorKeys != null) {
            deferredComparatorKeys.clear();
        }
        committedComparatorCount = 0;
    }

    /** Authorizes a native block/chunk write at {@code pos} inside {@code target}. Admits owned
     * footprint chunks immediately, claims unowned chunks lock-free via CAS and records them for
     * next tick, and throws {@link CrossIslandWriteException} on true cross-island conflict. */
    public boolean authorizeWrite(Level target, BlockPos pos) {
        if (target != this.level || pos == null) {
            return false;
        }
        return authorizeChunkWrite(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** Authorizes a write against {@code chunkKey} in this scope's bound world. */
    public boolean authorizeChunkWrite(long chunkKey) {
        if ((ownedChunks != null && ownedChunks.contains(chunkKey))
            || (extraOwnedChunks != null && extraOwnedChunks.contains(chunkKey))) {
            return true;
        }
        String recordKey = effectiveFootprintKey();
        if (isIntraIslandSubShardChunk(chunkKey)) {
            AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
            throw new CrossIslandWriteException(worldId, chunkKey, islandId, islandId);
        }
        int winner = claimBoard != null ? claimBoard.tryAuthorize(islandId, chunkKey) : -1;
        if (winner == islandId) {
            if (extraOwnedChunks == null) {
                extraOwnedChunks = new LongOpenHashSet(4);
            }
            extraOwnedChunks.add(chunkKey);
            AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
            return true;
        }
        AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
        ModCircuitBreaker.recordCrossIslandConflict(effectiveCircuitGroup(), domain, tier, gameTime);
        throw new CrossIslandWriteException(worldId, chunkKey, islandId, winner);
    }

    /** Checks whether {@code target} matches this scope's world for lock-free read fast paths. */
    public boolean matchesLevel(Level target) {
        return target == this.level;
    }

    /** Returns true when non-player {@code entity} resides in a chunk currently owned by this scope. */
    public boolean ownsEntityWrite(net.minecraft.world.entity.Entity entity) {
        if (entity == null || entity instanceof net.minecraft.world.entity.player.Player
                || entity.level() != this.level) {
            return false;
        }
        long chunkKey = ChunkPos.asLong(entity.getBlockX() >> 4, entity.getBlockZ() >> 4);
        return (ownedChunks != null && ownedChunks.contains(chunkKey))
            || (extraOwnedChunks != null && extraOwnedChunks.contains(chunkKey));
    }

    /** Enqueues {@code action} onto the active worker scope (mod wave, BE wave, tick wave, or
     * entity side-effects) for deterministic post-wave host execution; returns false if none is bound. */
    public static boolean deferOnActiveWorkerScope(Runnable action) {
        if (action == null) {
            return false;
        }
        ModWaveScope modScope = current();
        if (modScope != null) {
            modScope.deferPostAction(action);
            return true;
        }
        io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.Scope beScope =
            io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(action);
            return true;
        }
        io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.Scope tickScope =
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.current();
        if (tickScope != null) {
            tickScope.deferPostAction(action);
            return true;
        }
        return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
            .deferBroadcast(action);
    }

    /** Enqueues a world-consistency sync action onto the active worker scope so mutations that
     * already landed in chunk or bridge state cannot be dropped by a later cross-island conflict. */
    public static boolean deferWorldSyncOnActiveWorkerScope(Runnable action) {
        if (action == null) {
            return false;
        }
        ModWaveScope modScope = current();
        if (modScope != null) {
            modScope.deferWorldSyncAction(action);
            return true;
        }
        io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.Scope beScope =
            io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime.current();
        if (beScope != null) {
            beScope.deferPostAction(action);
            return true;
        }
        io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.Scope tickScope =
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.current();
        if (tickScope != null) {
            tickScope.deferPostAction(action);
            return true;
        }
        return io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
            .deferBroadcast(action);
    }

    /** Returns an island-local CollectingNeighborUpdater when inside a phase B/C mod wave. */
    public static CollectingNeighborUpdater workerNeighborUpdater(int maxChained) {
        ModWaveScope scope = current();
        if (scope == null || scope.level == null) {
            return null;
        }
        if (scope.localNeighborUpdater == null) {
            CollectingNeighborUpdater updater = new CollectingNeighborUpdater(scope.level, maxChained);
            if (updater instanceof WorkerNeighborUpdaterBridge bridge) {
                bridge.prts$markWorkerLocal();
            }
            scope.localNeighborUpdater = updater;
        }
        return scope.localNeighborUpdater;
    }

    /** Enqueues a world-consistency host sync (scheduled ticks, block updates, POI updates, or
     * reservation cleanup) that must survive cross-island conflict rollbacks because its underlying
     * state mutation has already been applied. */
    public void deferWorldSyncAction(Runnable action) {
        if (action == null) {
            return;
        }
        if (committedWorldSyncActions == null) {
            committedWorldSyncActions = new ArrayList<>(4);
        }
        committedWorldSyncActions.add(action);
    }

    /** Enqueues a return-less side effect for deterministic server-thread flush after the wave. */
    public void deferPostAction(Runnable action) {
        if (action == null) {
            return;
        }
        if (deferredPostActions == null) {
            deferredPostActions = new ArrayList<>(4);
        }
        deferredPostActions.add(action);
    }

    /** Defers a comparator output-signal update on the host thread, deduplicating repeated triggers
     * for the same block position within this island before any closure or BlockPos copy allocates. */
    public void deferComparatorUpdate(Level target, BlockPos pos, Block block) {
        if (target == null || pos == null) {
            return;
        }
        if (target != this.level) {
            BlockPos immutable = pos.immutable();
            deferPostAction(() -> target.updateNeighbourForOutputSignal(immutable, block));
            return;
        }
        if (deferredComparatorKeys == null) {
            deferredComparatorKeys = new LongOpenHashSet(8);
            deferredComparatorPositions = new ArrayList<>(8);
            deferredComparatorBlocks = new ArrayList<>(8);
        }
        if (deferredComparatorKeys.add(pos.asLong())) {
            deferredComparatorPositions.add(pos.immutable());
            deferredComparatorBlocks.add(block);
        }
    }

    /** Whether this island recorded at least one deferred comparator update. */
    public boolean hasDeferredComparators() {
        return deferredComparatorPositions != null && !deferredComparatorPositions.isEmpty();
    }

    /** Whether this island accumulated any host-thread deferred action or comparator update. */
    public boolean hasPendingHostFlush() {
        return (committedWorldSyncActions != null && !committedWorldSyncActions.isEmpty())
            || (deferredPostActions != null && !deferredPostActions.isEmpty())
            || (deferredComparatorPositions != null && !deferredComparatorPositions.isEmpty());
    }

    /** Runs all deferred post-wave actions in deterministic submission order on the host thread. */
    public void flushOnHost() {
        flushOnHost(null);
    }

    /** Runs deferred post-wave actions and comparator updates on the host thread, deduplicating
     * comparator positions across islands when {@code waveComparatorDedupe} is supplied. */
    public void flushOnHost(LongOpenHashSet waveComparatorDedupe) {
        if (committedWorldSyncActions != null) {
            for (int i = 0, n = committedWorldSyncActions.size(); i < n; i++) {
                committedWorldSyncActions.get(i).run();
            }
            committedWorldSyncActions.clear();
        }
        if (deferredPostActions != null) {
            for (int i = 0, n = deferredPostActions.size(); i < n; i++) {
                deferredPostActions.get(i).run();
            }
            deferredPostActions.clear();
        }
        committedPostActionCount = 0;
        if (deferredComparatorPositions != null && !deferredComparatorPositions.isEmpty()) {
            for (int i = 0, n = deferredComparatorPositions.size(); i < n; i++) {
                BlockPos pos = deferredComparatorPositions.get(i);
                if (waveComparatorDedupe != null && !waveComparatorDedupe.add(pos.asLong())) {
                    continue;
                }
                this.level.updateNeighbourForOutputSignal(pos, deferredComparatorBlocks.get(i));
            }
            deferredComparatorPositions.clear();
            deferredComparatorBlocks.clear();
            deferredComparatorKeys.clear();
        }
        committedComparatorCount = 0;
    }

    /** Creates a thread-private sub-shard scope sharing this island's chunk ownership and claim
     * board for safe intra-island checkerboard parallelism. */
    public ModWaveScope forkSubShard() {
        LongOpenHashSet rootOwned = parentOwnedChunks != null ? parentOwnedChunks : ownedChunks;
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, ownedChunks, rootOwned, claimBoard, false);
    }

    /** Creates a strict checkerboard sub-shard scope whose write set is narrowed to the 3x3 chunk
     * neighborhood of {@code ownChunk} so cross-shard remote writes fail closed and expand footprint. */
    public ModWaveScope forkSubShard(long ownChunk) {
        return forkSubShard(ownChunk, 1);
    }

    /** Creates a strict sub-shard scope covering the exact chunk rectangle
     * {@code [minCx..maxCx] x [minCz..maxCz]} for multi-chunk components. */
    public ModWaveScope forkSubShardBox(int minCx, int maxCx, int minCz, int maxCz) {
        int spanX = Math.max(1, maxCx - minCx + 1);
        int spanZ = Math.max(1, maxCz - minCz + 1);
        LongOpenHashSet localBox = new LongOpenHashSet(spanX * spanZ * 2);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                localBox.add(ChunkPos.asLong(cx, cz));
            }
        }
        LongOpenHashSet rootOwned = parentOwnedChunks != null ? parentOwnedChunks : ownedChunks;
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, localBox, rootOwned, claimBoard, true);
    }

    /** Creates a strict sub-shard scope whose write set matches {@code writeRadius} around
     * {@code ownChunk} (0 = own chunk only, 1 = 3x3 halo, 2 = 5x5 halo). */
    public ModWaveScope forkSubShard(long ownChunk, int writeRadius) {
        int radius = Math.max(0, Math.min(2, writeRadius));
        LongOpenHashSet localHalo;
        if (radius == 0) {
            localHalo = new LongOpenHashSet(2);
            localHalo.add(ownChunk);
        } else {
            int side = radius * 2 + 1;
            localHalo = new LongOpenHashSet(side * side * 2);
            int cx = ChunkPos.getX(ownChunk);
            int cz = ChunkPos.getZ(ownChunk);
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    localHalo.add(ChunkPos.asLong(cx + dx, cz + dz));
                }
            }
        }
        LongOpenHashSet rootOwned = parentOwnedChunks != null ? parentOwnedChunks : ownedChunks;
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, localHalo, rootOwned, claimBoard, true);
    }

    /** Merges deferred host actions and comparator updates collected by a sub-shard scope into
     * this parent scope in deterministic shard order. */
    public void mergeSubShard(ModWaveScope child) {
        if (child == null || child == this) {
            return;
        }
        if (child.committedWorldSyncActions != null && !child.committedWorldSyncActions.isEmpty()) {
            if (this.committedWorldSyncActions == null) {
                this.committedWorldSyncActions = new ArrayList<>(child.committedWorldSyncActions.size());
            }
            this.committedWorldSyncActions.addAll(child.committedWorldSyncActions);
            child.committedWorldSyncActions.clear();
        }
        if (child.deferredPostActions != null && !child.deferredPostActions.isEmpty()) {
            if (this.deferredPostActions == null) {
                this.deferredPostActions = new ArrayList<>(child.deferredPostActions.size());
            }
            this.deferredPostActions.addAll(child.deferredPostActions);
            child.deferredPostActions.clear();
        }
        child.committedPostActionCount = 0;
        if (child.deferredComparatorPositions != null && !child.deferredComparatorPositions.isEmpty()) {
            if (this.deferredComparatorKeys == null) {
                this.deferredComparatorKeys = new LongOpenHashSet(child.deferredComparatorPositions.size());
                this.deferredComparatorPositions = new ArrayList<>(child.deferredComparatorPositions.size());
                this.deferredComparatorBlocks = new ArrayList<>(child.deferredComparatorPositions.size());
            }
            for (int i = 0, n = child.deferredComparatorPositions.size(); i < n; i++) {
                BlockPos pos = child.deferredComparatorPositions.get(i);
                if (this.deferredComparatorKeys.add(pos.asLong())) {
                    this.deferredComparatorPositions.add(pos);
                    this.deferredComparatorBlocks.add(child.deferredComparatorBlocks.get(i));
                }
            }
            child.deferredComparatorPositions.clear();
            child.deferredComparatorBlocks.clear();
            child.deferredComparatorKeys.clear();
        }
        child.committedComparatorCount = 0;
    }

    public String worldId() {
        return worldId;
    }

    public int islandId() {
        return islandId;
    }

    public String circuitGroup() {
        return circuitGroup;
    }

    public ModDomain.Kind domain() {
        return domain;
    }

    public ModDomain.Tier tier() {
        return tier;
    }

    public long gameTime() {
        return gameTime;
    }
}
