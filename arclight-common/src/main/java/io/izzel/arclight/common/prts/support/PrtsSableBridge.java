/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional runtime bridge to the Sable sub-level physics mod. Resolves all handles lazily on first
 * use so PRTS carries zero compile-time dependency on Sable and incurs a single boolean check when
 * Sable is not installed.
 */
public final class PrtsSableBridge {

    private static final Logger LOGGER = LogManager.getLogger("PRTS-Sable");

    private static volatile boolean initialized;
    private static volatile boolean available;

    private static Object sableHelper;
    private static MethodHandle getContainerHandle;
    private static MethodHandle inBoundsIntIntHandle;
    private static MethodHandle getLoadedCountHandle;
    private static MethodHandle getAllSubLevelsHandle;
    private static MethodHandle getChunkHandle;
    private static MethodHandle getTrackingSubLevelHandle;
    private static MethodHandle physicsSystemHandle;
    private static MethodHandle getTicketManagerHandle;
    private static MethodHandle queryIntersectingHandle;
    private static MethodHandle distanceSquaredVec3Handle;
    private static MethodHandle fragileOnHitHandle;
    private static MethodHandle subLevelGetPlotHandle;

    private static Field physicsChunksField;
    private static Field originXField;
    private static Field originZField;
    private static Field logPlotSizeField;
    private static Field logSideLengthField;
    private static Field plotPosField;
    private static Constructor<?> boundingBox3dCtor;
    private static Constructor<?> reusedVectorsCtor;
    private static Object collisionResultNone;
    private static Object collisionResultConsume;

    private static final ThreadLocal<Object> THREAD_LOCAL_REUSED_VECTORS = new ThreadLocal<>();

    private static final AtomicBoolean RAYON_WARNED = new AtomicBoolean(false);
    private static final ThreadLocal<Boolean> DRAINING_PHYSICS_CALLBACKS =
        ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final ConcurrentHashMap<ServerLevel, ConcurrentLinkedQueue<Runnable>> DEFERRED_PHYSICS_CALLBACKS =
        new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ServerLevel, CoalescedEditBucket> DEFERRED_BLOCK_EDITS =
        new ConcurrentHashMap<>();

    /** Functional flusher for coalesced SableCommonEvents.handleBlockChange calls. */
    @FunctionalInterface
    public interface BlockEditFlusher {
        void flush(ServerLevel level, LevelChunk chunk, int x, int y, int z,
                   net.minecraft.world.level.block.state.BlockState oldState,
                   net.minecraft.world.level.block.state.BlockState newState);
    }

    private static final class DeferredBlockEdit {
        final LevelChunk chunk;
        final int x;
        final int y;
        final int z;
        final net.minecraft.world.level.block.state.BlockState firstOldState;
        volatile net.minecraft.world.level.block.state.BlockState latestNewState;
        final BlockEditFlusher flusher;

        DeferredBlockEdit(LevelChunk chunk, int x, int y, int z,
                          net.minecraft.world.level.block.state.BlockState oldState,
                          net.minecraft.world.level.block.state.BlockState newState,
                          BlockEditFlusher flusher) {
            this.chunk = chunk;
            this.x = x;
            this.y = y;
            this.z = z;
            this.firstOldState = oldState;
            this.latestNewState = newState;
            this.flusher = flusher;
        }
    }

    private static final class CoalescedEditBucket {
        final ConcurrentHashMap<Long, DeferredBlockEdit> byPos = new ConcurrentHashMap<>();
        final AtomicBoolean drainScheduled = new AtomicBoolean(false);
    }

    private PrtsSableBridge() {
    }

    /** Returns true when Sable is present and its core handles resolved cleanly. */
    public static boolean isAvailable() {
        if (!initialized) {
            init();
        }
        return available;
    }

    private static synchronized void init() {
        if (initialized) {
            return;
        }
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl == null) {
                cl = PrtsSableBridge.class.getClassLoader();
            }
            Class<?> sableClass = Class.forName("dev.ryanhcode.sable.Sable", false, cl);
            Field helperField = sableClass.getField("HELPER");
            sableHelper = helperField.get(null);

            Class<?> containerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer", false, cl);
            Class<?> serverContainerClass = Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer", false, cl);
            Class<?> companionClass = Class.forName("dev.ryanhcode.sable.ActiveSableCompanion", false, cl);
            Class<?> physicsSystemClass = Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem", false, cl);
            Class<?> ticketManagerClass = Class.forName("dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager", false, cl);
            Class<?> bbox3dClass = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3d", false, cl);
            Class<?> bbox3dcClass = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc", false, cl);

            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getContainerHandle = lookup.findStatic(containerClass, "getContainer",
                MethodType.methodType(containerClass, Level.class));
            inBoundsIntIntHandle = lookup.findVirtual(containerClass, "inBounds",
                MethodType.methodType(boolean.class, int.class, int.class));
            getLoadedCountHandle = lookup.findVirtual(containerClass, "getLoadedCount",
                MethodType.methodType(int.class));
            getAllSubLevelsHandle = lookup.findVirtual(containerClass, "getAllSubLevels",
                MethodType.methodType(java.util.List.class));
            getChunkHandle = lookup.findVirtual(containerClass, "getChunk",
                MethodType.methodType(LevelChunk.class, ChunkPos.class));
            getTrackingSubLevelHandle = lookup.findVirtual(companionClass, "getTrackingSubLevel",
                MethodType.methodType(Class.forName("dev.ryanhcode.sable.sublevel.SubLevel", false, cl), Entity.class));
            physicsSystemHandle = lookup.findVirtual(serverContainerClass, "physicsSystem",
                MethodType.methodType(physicsSystemClass));
            getTicketManagerHandle = lookup.findVirtual(physicsSystemClass, "getTicketManager",
                MethodType.methodType(ticketManagerClass));
            queryIntersectingHandle = lookup.findVirtual(containerClass, "queryIntersecting",
                MethodType.methodType(Iterable.class, bbox3dcClass));

            try {
                distanceSquaredVec3Handle = lookup.findVirtual(companionClass, "distanceSquaredWithSubLevels",
                    MethodType.methodType(double.class, Level.class, net.minecraft.core.Position.class,
                        double.class, double.class, double.class));
            } catch (Throwable ignored) {
                distanceSquaredVec3Handle = null;
            }

            physicsChunksField = ticketManagerClass.getDeclaredField("physicsChunks");
            physicsChunksField.setAccessible(true);
            originXField = containerClass.getDeclaredField("originX");
            originXField.setAccessible(true);
            originZField = containerClass.getDeclaredField("originZ");
            originZField.setAccessible(true);
            logPlotSizeField = containerClass.getDeclaredField("logPlotSize");
            logPlotSizeField.setAccessible(true);
            logSideLengthField = containerClass.getDeclaredField("logSideLength");
            logSideLengthField.setAccessible(true);

            boundingBox3dCtor = bbox3dClass.getConstructor(
                double.class, double.class, double.class, double.class, double.class, double.class);
            try {
                Class<?> reusedClass = Class.forName("dev.ryanhcode.sable.api.math.LevelReusedVectors", false, cl);
                reusedVectorsCtor = reusedClass.getConstructor();
            } catch (Throwable ignored) {
                reusedVectorsCtor = null;
            }

            try {
                Class<?> resultClass = Class.forName(
                    "dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback$CollisionResult", false, cl);
                collisionResultNone = resultClass.getField("NONE").get(null);
                Class<?> jomlConvClass = Class.forName("dev.ryanhcode.sable.companion.math.JOMLConversion", false, cl);
                Object zeroVec = jomlConvClass.getField("ZERO").get(null);
                Class<?> vec3dcClass = Class.forName("org.joml.Vector3dc", false, cl);
                Constructor<?> resCtor = resultClass.getConstructor(vec3dcClass, boolean.class);
                collisionResultConsume = resCtor.newInstance(zeroVec, Boolean.TRUE);
                Class<?> fragileClass = Class.forName(
                    "dev.ryanhcode.sable.physics.callback.FragileBlockCallback", false, cl);
                Class<?> vec3dClass = Class.forName("org.joml.Vector3d", false, cl);
                fragileOnHitHandle = lookup.findVirtual(fragileClass, "onHit",
                    MethodType.methodType(resultClass, ServerLevel.class, BlockPos.class,
                        net.minecraft.world.level.block.state.BlockState.class, vec3dClass));
            } catch (Throwable ignored) {
                collisionResultNone = null;
                collisionResultConsume = null;
                fragileOnHitHandle = null;
            }

            try {
                Class<?> subLevelClass = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel", false, cl);
                Class<?> plotClass = Class.forName("dev.ryanhcode.sable.sublevel.plot.LevelPlot", false, cl);
                subLevelGetPlotHandle = lookup.findVirtual(subLevelClass, "getPlot",
                    MethodType.methodType(plotClass));
                plotPosField = plotClass.getField("plotPos");
                plotPosField.setAccessible(true);
            } catch (Throwable ignored) {
                subLevelGetPlotHandle = null;
                plotPosField = null;
            }

            available = true;
        } catch (Throwable ignored) {
            available = false;
        } finally {
            initialized = true;
        }
    }

    /** Logs a one-shot startup warning when Sable is loaded without RAYON_NUM_THREADS=1. */
    public static void warnIfRayonThreadsUnset() {
        if (!RAYON_WARNED.compareAndSet(false, true)) {
            return;
        }
        String rayon = System.getenv("RAYON_NUM_THREADS");
        if (!"1".equals(rayon)) {
            LOGGER.warn("Sable native physics is active without RAYON_NUM_THREADS=1 (current: {}). "
                + "Set RAYON_NUM_THREADS=1 in the server launch environment to prevent native Rayon "
                + "collision-buffer panics and unattached JNI callback aborts.", rayon);
        }
    }

    /** Returns true when chunk coordinates (cx, cz) lie inside the level's SubLevel plot region. */
    public static boolean isInSubLevelBounds(@Nullable Level level, int chunkX, int chunkZ) {
        if (level == null || !isAvailable()) {
            return false;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            return container != null && (boolean) inBoundsIntIntHandle.invoke(container, chunkX, chunkZ);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Returns true when both chunk coordinates lie outside the level's SubLevel plot region. */
    public static boolean bothOutsideSubLevelBounds(@Nullable Level level, int cx1, int cz1, int cx2, int cz2) {
        if (level == null || !isAvailable()) {
            return true;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null) {
                return true;
            }
            return !(boolean) inBoundsIntIntHandle.invoke(container, cx1, cz1)
                && !(boolean) inBoundsIntIntHandle.invoke(container, cx2, cz2);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Returns true when the level currently hosts at least one active SubLevel. */
    public static boolean hasSubLevels(@Nullable Level level) {
        if (level == null || !isAvailable()) {
            return false;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            return container != null && (int) getLoadedCountHandle.invoke(container) > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Returns true when the entity is currently tracking/standing on a SubLevel. */
    public static boolean isTrackingSubLevel(@Nullable Entity entity) {
        if (entity == null || !isAvailable() || sableHelper == null) {
            return false;
        }
        try {
            return getTrackingSubLevelHandle.invoke(sableHelper, entity) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Returns true when the player is tracking a SubLevel or within 1.5 blocks of one. */
    public static boolean isNearOrTrackingSubLevel(@Nullable ServerPlayer player) {
        if (player == null || !isAvailable()) {
            return false;
        }
        if (isTrackingSubLevel(player)) {
            return true;
        }
        Level level = player.level();
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null || (int) getLoadedCountHandle.invoke(container) <= 0) {
                return false;
            }
            AABB box = player.getBoundingBox().inflate(1.5D);
            Object queryBox = boundingBox3dCtor.newInstance(
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
            Iterable<?> hits = (Iterable<?>) queryIntersectingHandle.invoke(container, queryBox);
            return hits != null && hits.iterator().hasNext();
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Fetches a resident SubLevel plot chunk for worker-thread read paths without triggering cold loads. */
    @Nullable
    public static LevelChunk getPlotChunkNow(@Nullable ServerLevel level, int chunkX, int chunkZ) {
        if (level == null || !isAvailable()) {
            return null;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null || !(boolean) inBoundsIntIntHandle.invoke(container, chunkX, chunkZ)) {
                return null;
            }
            return (LevelChunk) getChunkHandle.invoke(container, new ChunkPos(chunkX, chunkZ));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Computes SubLevel-aware squared distance when Sable is loaded, or plain Euclidean distance otherwise. */
    public static double distanceSquaredWithSubLevels(Level level, net.minecraft.core.Position from,
                                                      double x, double y, double z) {
        if (isAvailable() && sableHelper != null && distanceSquaredVec3Handle != null) {
            try {
                return (double) distanceSquaredVec3Handle.invoke(sableHelper, level, from, x, y, z);
            } catch (Throwable ignored) {
                // Fall back to Euclidean distance if Sable companion fails.
            }
        }
        double dx = from.x() - x;
        double dy = from.y() - y;
        double dz = from.z() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Returns true when a main-world section or any of its 6 face neighbors is currently tracked
     * by Sable's PhysicsChunkTicketManager. Returns true on lookup failure to stay conservative.
     */
    public static boolean isSectionTrackedByPhysics(ServerLevel level, int sectionX, int sectionY, int sectionZ) {
        if (!isAvailable()) {
            return false;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null || (int) getLoadedCountHandle.invoke(container) <= 0) {
                return false;
            }
            Object physicsSystem = physicsSystemHandle.invoke(container);
            if (physicsSystem == null) {
                return false;
            }
            Object ticketManager = getTicketManagerHandle.invoke(physicsSystem);
            if (ticketManager == null) {
                return false;
            }
            Map<?, ?> physicsChunks = (Map<?, ?>) physicsChunksField.get(ticketManager);
            if (physicsChunks == null || physicsChunks.isEmpty()) {
                return false;
            }
            if (physicsChunks.containsKey(SectionPos.of(sectionX, sectionY, sectionZ))) {
                return true;
            }
            return physicsChunks.containsKey(SectionPos.of(sectionX + 1, sectionY, sectionZ))
                || physicsChunks.containsKey(SectionPos.of(sectionX - 1, sectionY, sectionZ))
                || physicsChunks.containsKey(SectionPos.of(sectionX, sectionY + 1, sectionZ))
                || physicsChunks.containsKey(SectionPos.of(sectionX, sectionY - 1, sectionZ))
                || physicsChunks.containsKey(SectionPos.of(sectionX, sectionY, sectionZ + 1))
                || physicsChunks.containsKey(SectionPos.of(sectionX, sectionY, sectionZ - 1));
        } catch (Throwable ignored) {
            return true;
        }
    }

    /** Enqueues a world-mutating physics callback to run after native physicsTick releases its read lock. */
    public static void enqueueDeferredPhysicsCallback(ServerLevel level, Runnable action) {
        if (level == null || action == null) {
            return;
        }
        DEFERRED_PHYSICS_CALLBACKS
            .computeIfAbsent(level, ignored -> new ConcurrentLinkedQueue<>())
            .add(action);
    }

    /** Returns true while the current thread is draining deferred physics collision callbacks. */
    public static boolean isDrainingPhysicsCallbacks() {
        return Boolean.TRUE.equals(DRAINING_PHYSICS_CALLBACKS.get());
    }

    /** Drains all deferred physics collision callbacks for the given level on the main thread. */
    public static void drainDeferredPhysicsCallbacks(ServerLevel level) {
        Queue<Runnable> queue = DEFERRED_PHYSICS_CALLBACKS.get(level);
        if (queue == null || queue.isEmpty()) {
            return;
        }
        DRAINING_PHYSICS_CALLBACKS.set(Boolean.TRUE);
        try {
            Runnable task;
            while ((task = queue.poll()) != null) {
                try {
                    task.run();
                } catch (Throwable t) {
                    LOGGER.error("Deferred Sable physics callback threw an exception", t);
                }
            }
        } finally {
            DRAINING_PHYSICS_CALLBACKS.set(Boolean.FALSE);
        }
    }

    /** Returns the active SubLevel collection for a level, or null if unavailable. */
    @Nullable
    public static java.util.Collection<?> getAllSubLevels(@Nullable Level level) {
        if (level == null || !isAvailable() || getAllSubLevelsHandle == null) {
            return null;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            return container == null ? null : (java.util.Collection<?>) getAllSubLevelsHandle.invoke(container);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Records a worker-deferred block edit coalesced by BlockPos. Returns true if the caller
     * claimed the single drain slot for this wave and should schedule a host drain callback.
     */
    public static boolean enqueueDeferredBlockEdit(ServerLevel level, LevelChunk chunk,
                                                   int x, int y, int z,
                                                   net.minecraft.world.level.block.state.BlockState oldState,
                                                   net.minecraft.world.level.block.state.BlockState newState,
                                                   BlockEditFlusher flusher) {
        CoalescedEditBucket bucket = DEFERRED_BLOCK_EDITS.computeIfAbsent(level, ignored -> new CoalescedEditBucket());
        long posKey = BlockPos.asLong(x, y, z);
        bucket.byPos.compute(posKey, (k, existing) -> {
            if (existing == null) {
                return new DeferredBlockEdit(chunk, x, y, z, oldState, newState, flusher);
            }
            existing.latestNewState = newState;
            return existing;
        });
        return bucket.drainScheduled.compareAndSet(false, true);
    }

    /** Drains all coalesced worker block edits for {@code level}, skipping no-op round-trips. */
    public static void drainDeferredBlockEdits(@Nullable ServerLevel level) {
        if (level == null) {
            return;
        }
        CoalescedEditBucket bucket = DEFERRED_BLOCK_EDITS.get(level);
        if (bucket == null) {
            return;
        }
        bucket.drainScheduled.set(false);
        if (bucket.byPos.isEmpty()) {
            return;
        }
        for (Long key : bucket.byPos.keySet()) {
            DeferredBlockEdit edit = bucket.byPos.remove(key);
            if (edit == null || edit.firstOldState == edit.latestNewState) {
                continue;
            }
            try {
                edit.flusher.flush(level, edit.chunk, edit.x, edit.y, edit.z,
                    edit.firstOldState, edit.latestNewState);
            } catch (Throwable t) {
                LOGGER.error("Coalesced Sable handleBlockChange failed at ({},{},{})",
                    edit.x, edit.y, edit.z, t);
            }
        }
    }

    /** Clears deferred callback queues for an unloaded level. */
    public static void clearLevel(ServerLevel level) {
        if (level != null) {
            DEFERRED_PHYSICS_CALLBACKS.remove(level);
            DEFERRED_BLOCK_EDITS.remove(level);
            PrtsSableSpatialGrid.clearLevel(level);
        }
    }

    /** Returns the cached CollisionResult(ZERO, true) or NONE fallback for deferred collision handlers. */
    @Nullable
    public static Object deferredCollisionResult(boolean consumeContact) {
        if (!isAvailable()) {
            return null;
        }
        return consumeContact && collisionResultConsume != null ? collisionResultConsume : collisionResultNone;
    }

    /** Invokes FragileBlockCallback.onHit (virtually dispatching to subclasses) during post-step drain. */
    public static void invokeCollisionOnHit(Object callback, ServerLevel level, BlockPos pos,
                                            net.minecraft.world.level.block.state.BlockState state,
                                            Object impactVelocity) {
        if (fragileOnHitHandle == null || callback == null || level == null || pos == null || state == null) {
            return;
        }
        try {
            fragileOnHitHandle.invoke(callback, level, pos, state, impactVelocity);
        } catch (Throwable t) {
            LOGGER.error("Deferred Sable onHit callback failed at {}", pos, t);
        }
    }

    /** Returns a per-thread LevelReusedVectors instance for parallel workers, or null if unavailable. */
    @Nullable
    public static Object threadLocalReusedVectors() {
        Object cached = THREAD_LOCAL_REUSED_VECTORS.get();
        if (cached != null) {
            return cached;
        }
        if (!isAvailable() || reusedVectorsCtor == null) {
            return null;
        }
        try {
            Object created = reusedVectorsCtor.newInstance();
            THREAD_LOCAL_REUSED_VECTORS.set(created);
            return created;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Allocates a Sable BoundingBox3d for immutable VoxelShape box caching. */
    @Nullable
    public static Object newBoundingBox3d(double minX, double minY, double minZ,
                                          double maxX, double maxY, double maxZ) {
        if (!isAvailable() || boundingBox3dCtor == null) {
            return null;
        }
        try {
            return boundingBox3dCtor.newInstance(minX, minY, minZ, maxX, maxY, maxZ);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Returns the plot slot index (>= 0) when (chunkX, chunkZ) falls inside the level's SubLevel
     * plot grid, or -1 for ordinary main-world chunks. Uses pure integer math with zero allocation.
     */
    public static int plotIndexAt(@Nullable Level level, int chunkX, int chunkZ) {
        if (level == null || !isAvailable()) {
            return -1;
        }
        try {
            Object container = getContainerHandle.invoke(level);
            if (container == null) {
                return -1;
            }
            int logPlot = logPlotSizeField.getInt(container);
            int localX = (chunkX >> logPlot) - originXField.getInt(container);
            int localZ = (chunkZ >> logPlot) - originZField.getInt(container);
            int side = 1 << logSideLengthField.getInt(container);
            if (localX < 0 || localX >= side || localZ < 0 || localZ >= side) {
                return -1;
            }
            return (localZ << logSideLengthField.getInt(container)) + localX;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Returns a lightweight re-entrant iterator over an immutable array outside any mixin package. */
    public static java.util.Iterator<Object> arrayIterator(@Nullable Object[] snapshot) {
        if (snapshot == null || snapshot.length == 0) {
            return java.util.Collections.emptyIterator();
        }
        return new ArrayIterator(snapshot);
    }

    private static final class ArrayIterator implements java.util.Iterator<Object> {
        private final Object[] snapshot;
        private int idx;

        ArrayIterator(Object[] snapshot) {
            this.snapshot = snapshot;
        }

        @Override
        public boolean hasNext() {
            return this.idx < this.snapshot.length;
        }

        @Override
        public Object next() {
            if (this.idx >= this.snapshot.length) {
                throw new java.util.NoSuchElementException();
            }
            return this.snapshot[this.idx++];
        }
    }

    /**
     * Returns the plot slot index (>= 0) for an entity standing on or inside a SubLevel, or -1
     * when the entity is in the main world and not tracking any SubLevel.
     */
    public static int entitySubLevelPlotIndex(@Nullable Entity entity) {
        if (entity == null || !isAvailable() || sableHelper == null) {
            return -1;
        }
        Level level = entity.level();
        int byPos = plotIndexAt(level, entity.getBlockX() >> 4, entity.getBlockZ() >> 4);
        if (byPos >= 0) {
            return byPos;
        }
        if (subLevelGetPlotHandle == null || plotPosField == null) {
            return -1;
        }
        try {
            Object subLevel = getTrackingSubLevelHandle.invoke(sableHelper, entity);
            if (subLevel == null) {
                return -1;
            }
            Object plot = subLevelGetPlotHandle.invoke(subLevel);
            if (plot == null) {
                return -1;
            }
            ChunkPos plotPos = (ChunkPos) plotPosField.get(plot);
            Object container = getContainerHandle.invoke(level);
            if (plotPos == null || container == null) {
                return -1;
            }
            int logSide = logSideLengthField.getInt(container);
            int localX = plotPos.x - originXField.getInt(container);
            int localZ = plotPos.z - originZField.getInt(container);
            int side = 1 << logSide;
            if (localX < 0 || localX >= side || localZ < 0 || localZ >= side) {
                return -1;
            }
            return (localZ << logSide) + localX;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** Copies a JOML Vector3d so deferred callbacks never observe mutated native buffers. */
    public static Object copyVector3d(Object vec3d) {
        if (vec3d instanceof Vector3dc v) {
            return new Vector3d(v);
        }
        return vec3d;
    }
}
