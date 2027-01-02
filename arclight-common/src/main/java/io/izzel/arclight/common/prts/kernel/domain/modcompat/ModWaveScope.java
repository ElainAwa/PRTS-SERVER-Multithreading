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
import java.util.function.LongToIntFunction;

/** Worker execution scope for phase B/C mod compatibility waves. Grants direct native writes inside
 * an island's exclusive chunk footprint, supports lock-free CAS claiming of unowned chunks with
 * automatic footprint expansion, and fails closed without blocking or replaying on true cross-island
 * write conflicts. */
public final class ModWaveScope {

    /** Bridge implemented by the CollectingNeighborUpdater mixin to mark worker-local instances. */
    public interface WorkerNeighborUpdaterBridge {
        void prts$markWorkerLocal();
    }

    /** Bridge implemented on ChunkAccess to inspect pending BlockEntity NBT without mutating it. */
    public interface PendingBeAccess {
        boolean prts$hasPendingBlockEntity(BlockPos pos);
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
        private final LongToIntFunction declaredOwner;
        private final LongToIntFunction secondaryDeclaredOwner;
        private final int secondaryIdOffset;
        private volatile ConcurrentHashMap<Long, Integer> dynamicClaims;

        public WaveClaimBoard(String worldId, Long2IntOpenHashMap declaredOwner) {
            this(worldId, declaredOwner, null, 0);
        }

        public WaveClaimBoard(String worldId, Long2IntOpenHashMap declaredOwner,
                              Long2IntOpenHashMap secondaryDeclaredOwner, int secondaryIdOffset) {
            this(worldId, secondaryIdOffset,
                declaredOwner == null ? null : key -> declaredOwner.getOrDefault(key, -1),
                secondaryDeclaredOwner == null ? null : key -> secondaryDeclaredOwner.getOrDefault(key, -1));
        }

        /** Includes singleton waves, whose owner index lives directly in their island footprint. */
        public static WaveClaimBoard forWaves(String worldId, ModTopologyWaveRuntime.PreparedWave bounded,
                                               ModTopologyWaveRuntime.PreparedWave lanes) {
            return new WaveClaimBoard(worldId, bounded.islandCount(), bounded::ownerIslandOf, lanes::ownerIslandOf);
        }

        private WaveClaimBoard(String worldId, int secondaryIdOffset, LongToIntFunction declaredOwner,
                               LongToIntFunction secondaryDeclaredOwner) {
            this.worldId = worldId;
            this.declaredOwner = declaredOwner;
            this.secondaryDeclaredOwner = secondaryDeclaredOwner;
            this.secondaryIdOffset = secondaryIdOffset;
        }

        /** Attempts to authorize island {@code islandId} to write {@code chunkKey}. Returns the
         * owning island id ({@code islandId} on success; another island id or {@link #MULTI_OWNER}
         * on conflict without allowing dynamic claims to steal declared boundary chunks). */
        int tryAuthorize(int islandId, long chunkKey) {
            int owner = declaredOwnerOf(chunkKey);
            if (owner != -1) {
                return owner;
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

        private int declaredOwnerOf(long key) {
            int owner = declaredOwner == null ? -1 : declaredOwner.applyAsInt(key);
            if (owner != -1 || secondaryDeclaredOwner == null) {
                return owner;
            }
            int secondary = secondaryDeclaredOwner.applyAsInt(key);
            return secondary < 0 ? secondary : secondaryIdOffset + secondary;
        }
    }

    private record ShardBounds(int minX, int maxX, int minZ, int maxZ, int minSy, int maxSy) {
        ShardBounds(int minX, int maxX, int minZ, int maxZ) {
            this(minX, maxX, minZ, maxZ, Integer.MIN_VALUE, Integer.MAX_VALUE);
        }

        boolean isSectionScoped() {
            return minSy != Integer.MIN_VALUE || maxSy != Integer.MAX_VALUE;
        }

        boolean contains(long key) {
            int x = ChunkPos.getX(key);
            int z = ChunkPos.getZ(key);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }

        boolean contains(long key, int sy) {
            int x = ChunkPos.getX(key);
            int z = ChunkPos.getZ(key);
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ
                && sy >= minSy && sy <= maxSy;
        }

        ShardBounds intersect(ShardBounds other) {
            return new ShardBounds(Math.max(minX, other.minX), Math.min(maxX, other.maxX),
                Math.max(minZ, other.minZ), Math.min(maxZ, other.maxZ),
                Math.max(minSy, other.minSy), Math.min(maxSy, other.maxSy));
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
    private final ShardBounds bounds;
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
            ownedChunks, claimBoard, null);
    }

    private ModWaveScope(ServerLevel level, String worldId, int islandId, String footprintKey,
                         String circuitGroup, ModDomain.Kind domain, ModDomain.Tier tier,
                         long gameTime, LongOpenHashSet ownedChunks, WaveClaimBoard claimBoard, ShardBounds bounds) {
        this.level = level;
        this.worldId = worldId;
        this.islandId = islandId;
        this.footprintKey = footprintKey;
        this.circuitGroup = circuitGroup;
        this.domain = domain;
        this.tier = tier;
        this.gameTime = gameTime;
        this.ownedChunks = ownedChunks;
        this.claimBoard = claimBoard;
        this.bounds = bounds;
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

    /** Whether the calling thread is executing inside a 3D vertical section-scoped sub-shard. */
    public static boolean isSectionScopedActive() {
        ModWaveScope cur = current();
        return cur != null && cur.bounds != null && cur.bounds.isSectionScoped();
    }

    /** Whether this scope is restricted to a 3D vertical section band within a chunk. */
    public boolean isSectionScoped() {
        return bounds != null && bounds.isSectionScoped();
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

    private boolean ownsChunk(long key) {
        return (bounds == null || bounds.contains(key))
            && ((ownedChunks != null && ownedChunks.contains(key))
                || (extraOwnedChunks != null && extraOwnedChunks.contains(key)));
    }

    private boolean ownsChunkAt(long key, int sy) {
        return (bounds == null || bounds.contains(key, sy))
            && ((ownedChunks != null && ownedChunks.contains(key))
                || (extraOwnedChunks != null && extraOwnedChunks.contains(key)));
    }

    // A dynamic claim identifies only the island. Two sibling shards could both win it.
    // Record misses for repartitioning without granting any new rights during a split wave.
    private int conflictOwner(long key) {
        if (ownedChunks != null && ownedChunks.contains(key)) {
            return islandId;
        }
        if (claimBoard == null) {
            return -1;
        }
        int owner = claimBoard.declaredOwnerOf(key);
        var claims = claimBoard.dynamicClaims;
        return owner == -1 && claims != null ? claims.getOrDefault(key, -1) : owner;
    }

    /** Non-throwing variant of {@link #authorizeWrite(Level, BlockPos)}: claims unowned chunks
     * lock-free and records cross-island or cross-shard chunks in {@link AdaptiveFootprintRegistry}
     * before returning {@code false} without authorizing concurrent writes into sibling shards. */
    public boolean tryAuthorizeWrite(Level target, BlockPos pos) {
        if (target != this.level || pos == null) {
            return false;
        }
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        int sy = pos.getY() >> 4;
        if (ownsChunkAt(chunkKey, sy)) {
            return true;
        }
        String recordKey = effectiveFootprintKey();
        if (bounds != null) {
            if (bounds.isSectionScoped() && bounds.contains(chunkKey)) {
                ModTopologyWaveRuntime.recordSectionEscape(worldId, chunkKey);
            }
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

    /** Fails closed on any chunk-wide or host-escalated mutation inside a 3D section-scoped
     * sub-shard, disabling 3D splitting on the affected chunk(s) so the next tick uses 2D mode. */
    public CrossIslandWriteException failClosedSectionEscape(BlockPos pos) {
        if (bounds != null && bounds.isSectionScoped()) {
            for (int cx = bounds.minX; cx <= bounds.maxX; cx++) {
                for (int cz = bounds.minZ; cz <= bounds.maxZ; cz++) {
                    ModTopologyWaveRuntime.recordSectionEscape(worldId, ChunkPos.asLong(cx, cz));
                }
            }
        }
        if (pos != null) {
            ModTopologyWaveRuntime.recordSectionEscape(worldId, ChunkPos.asLong(pos));
            return failClosedCrossIslandWrite(pos);
        }
        // Avoid recording sentinel 0L (ChunkPos(0, 0) spawn) into AdaptiveFootprintRegistry or
        // charging a spurious cross-island circuit-breaker strike when no BlockPos is available.
        long fallbackChunkKey = bounds != null ? ChunkPos.asLong(bounds.minX, bounds.minZ) : 0L;
        rollbackUncommittedDeferredActions();
        return new CrossIslandWriteException(worldId, fallbackChunkKey, islandId, islandId);
    }

    /** Fails closed when a write collides with a chunk held by a sibling island or sub-shard. */
    public CrossIslandWriteException failClosedCrossIslandWrite(BlockPos pos) {
        long chunkKey = pos != null ? ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4) : 0L;
        AdaptiveFootprintRegistry.recordChunk(worldId, effectiveFootprintKey(), chunkKey);
        int owner = conflictOwner(chunkKey);
        if (owner != islandId) {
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
        long chunkKey = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        if (bounds != null && bounds.isSectionScoped()) {
            int sy = pos.getY() >> 4;
            if (ownsChunkAt(chunkKey, sy)) {
                return true;
            }
            if (bounds.contains(chunkKey)) {
                ModTopologyWaveRuntime.recordSectionEscape(worldId, chunkKey);
            }
            AdaptiveFootprintRegistry.recordChunk(worldId, effectiveFootprintKey(), chunkKey);
            int owner = conflictOwner(chunkKey);
            if (owner != islandId) {
                ModCircuitBreaker.recordCrossIslandConflict(effectiveCircuitGroup(), domain, tier, gameTime);
            }
            throw new CrossIslandWriteException(worldId, chunkKey, islandId, owner);
        }
        return authorizeChunkWrite(chunkKey);
    }

    /** Authorizes a write against {@code chunkKey} in this scope's bound world. */
    public boolean authorizeChunkWrite(long chunkKey) {
        if (bounds != null && bounds.isSectionScoped()) {
            if (bounds.contains(chunkKey)) {
                ModTopologyWaveRuntime.recordSectionEscape(worldId, chunkKey);
            }
            AdaptiveFootprintRegistry.recordChunk(worldId, effectiveFootprintKey(), chunkKey);
            int owner = conflictOwner(chunkKey);
            if (owner != islandId) {
                ModCircuitBreaker.recordCrossIslandConflict(effectiveCircuitGroup(), domain, tier, gameTime);
            }
            rollbackUncommittedDeferredActions();
            throw new CrossIslandWriteException(worldId, chunkKey, islandId, owner);
        }
        if (ownsChunk(chunkKey)) {
            return true;
        }
        String recordKey = effectiveFootprintKey();
        if (bounds != null) {
            AdaptiveFootprintRegistry.recordChunk(worldId, recordKey, chunkKey);
            int owner = conflictOwner(chunkKey);
            if (owner != islandId) {
                ModCircuitBreaker.recordCrossIslandConflict(effectiveCircuitGroup(), domain, tier, gameTime);
            }
            throw new CrossIslandWriteException(worldId, chunkKey, islandId, owner);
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
        return ownsChunkAt(chunkKey, entity.getBlockY() >> 4);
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
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, ownedChunks, claimBoard, bounds);
    }

    /** Creates a strict checkerboard sub-shard scope whose write set is narrowed to the 3x3 chunk
     * neighborhood of {@code ownChunk} so cross-shard remote writes fail closed and expand footprint. */
    public ModWaveScope forkSubShard(long ownChunk) {
        return forkSubShard(ownChunk, 1);
    }

    /** Creates a strict sub-shard scope covering the exact chunk rectangle
     * {@code [minCx..maxCx] x [minCz..maxCz]} for multi-chunk components. */
    public ModWaveScope forkSubShardBox(int minCx, int maxCx, int minCz, int maxCz) {
        ShardBounds child = new ShardBounds(minCx, maxCx, minCz, maxCz);
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, ownedChunks, claimBoard, bounds == null ? child : bounds.intersect(child));
    }

    /** Creates a strict 3D sub-shard scope covering {@code [minCx..maxCx] x [minCz..maxCz] x [minSy..maxSy]}
     * so vertically disjoint sections of the same chunk fail closed on cross-section writes. */
    public ModWaveScope forkSubShardBox3D(int minCx, int maxCx, int minCz, int maxCz, int minSy, int maxSy) {
        ShardBounds child = new ShardBounds(minCx, maxCx, minCz, maxCz, minSy, maxSy);
        return new ModWaveScope(level, worldId, islandId, footprintKey, circuitGroup,
            domain, tier, gameTime, ownedChunks, claimBoard, bounds == null ? child : bounds.intersect(child));
    }

    /** Narrows the parent's declared write set to a square around the shard center. */
    public ModWaveScope forkSubShard(long ownChunk, int writeRadius) {
        int radius = Math.max(0, Math.min(2, writeRadius));
        int cx = ChunkPos.getX(ownChunk);
        int cz = ChunkPos.getZ(ownChunk);
        return forkSubShardBox(cx - radius, cx + radius, cz - radius, cz + radius);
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
