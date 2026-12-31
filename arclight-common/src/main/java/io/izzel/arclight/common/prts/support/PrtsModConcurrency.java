/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.collect.MapMaker;
import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectFunction;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.AbstractObject2IntMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Random;
import java.util.RandomAccess;
import java.util.Set;
import java.util.SortedMap;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Thread-safe random proxies, leaf-locked store helpers, and concurrent collections for mod adaptation. */
public final class PrtsModConcurrency {

    private static final Random THREAD_LOCAL_RANDOM_PROXY = new ThreadLocalRandomProxy();
    private static final ClassValue<Boolean> EXACT_PASSIVE_CREATE_KINETIC = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            return "com.simibubi.create.content.kinetics.simpleRelays.SimpleKineticBlockEntity".equals(name)
                || "com.simibubi.create.content.kinetics.gearbox.GearboxBlockEntity".equals(name)
                || "com.simibubi.create.content.kinetics.simpleRelays.BracketedKineticBlockEntity".equals(name)
                || "com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedShaftBlockEntity".equals(name);
        }
    };

    private PrtsModConcurrency() {
    }

    /** Returns true only for exact whitelisted passive Create kinetic block-entity classes. */
    public static boolean isExactPassiveCreateKinetic(Class<?> type) {
        return type != null && EXACT_PASSIVE_CREATE_KINETIC.get(type);
    }

    /** Marker exposing a per-store leaf synchronization monitor. */
    public interface LeafLockHolder {
        Object prts$leafLock();
    }

    /** Bridge exposed by Create MechanicalCrafterBlockEntity to flag neighbor redstone changes. */
    public interface RedstoneDirtyBridge {
        void prts$markRedstoneDirty();
    }

    /** Bridge exposed by Create ArmInteractionPoint for zero-reflection handler and validity checks. */
    public interface ArmPointHandlerBridge {
        Object prts$getPointHandler(Object arm);

        int prts$getPointSlotCount(Object arm);

        boolean prts$isPointValid();

        boolean prts$usesDirectItemHandler();
    }

    private static final ClassValue<Boolean> DIRECT_ARM_POINT_CACHE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                if ("com.simibubi.create.content.kinetics.mechanicalArm.ArmInteractionPoint".equals(cur.getName())) {
                    return Boolean.TRUE;
                }
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    String mn = m.getName();
                    if ("getHandler".equals(mn) || "extract".equals(mn)
                        || "insert".equals(mn) || "getSlotCount".equals(mn)) {
                        return Boolean.FALSE;
                    }
                }
            }
            return Boolean.FALSE;
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> ARM_SELECTION_MODE_FIELD = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                try {
                    java.lang.reflect.Field f = cur.getDeclaredField("selectionMode");
                    f.setAccessible(true);
                    return java.lang.invoke.MethodHandles.lookup().unreflectGetter(f);
                } catch (NoSuchFieldException ignored) {
                } catch (Throwable ignored) {
                    return null;
                }
            }
            return null;
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> SCROLL_OPTION_GET = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            try {
                java.lang.reflect.Method m = type.getMethod("get");
                m.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflect(m);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> SMART_BE_GET_BEHAVIOURS = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            try {
                java.lang.reflect.Method m = type.getMethod("getAllBehaviours");
                m.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflect(m);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> ARM_POINT_GET_HANDLER = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            return findSingleArgMethod(type, "getHandler");
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> ARM_POINT_GET_SLOT_COUNT = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            return findSingleArgMethod(type, "getSlotCount");
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> ARM_DISTRIBUTABLE_AMOUNT = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if ("getDistributableAmount".equals(m.getName()) && m.getParameterCount() == 2) {
                        try {
                            m.setAccessible(true);
                            return java.lang.invoke.MethodHandles.lookup().unreflect(m);
                        } catch (Throwable ignored) {
                            return null;
                        }
                    }
                }
            }
            return null;
        }
    };

    private static java.lang.invoke.MethodHandle findSingleArgMethod(Class<?> type, String name) {
        for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
            for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                if (name.equals(m.getName()) && m.getParameterCount() == 1) {
                    try {
                        m.setAccessible(true);
                        return java.lang.invoke.MethodHandles.lookup().unreflect(m);
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /** Returns true when a Create SmartBlockEntity has no attached BlockEntityBehaviours. */
    public static boolean smartBlockEntityHasNoBehaviours(Object smartBe) {
        if (smartBe == null) {
            return false;
        }
        java.lang.invoke.MethodHandle mh = SMART_BE_GET_BEHAVIOURS.get(smartBe.getClass());
        if (mh == null) {
            return false;
        }
        try {
            Object res = mh.invoke(smartBe);
            return res instanceof Collection<?> c && c.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Invokes Create ArmInteractionPoint.getHandler(ArmBlockEntity) via cached MethodHandle. */
    public static Object armPointGetHandler(Object point, Object arm) {
        if (point == null || arm == null) {
            return null;
        }
        java.lang.invoke.MethodHandle mh = ARM_POINT_GET_HANDLER.get(point.getClass());
        if (mh == null) {
            return null;
        }
        try {
            return mh.invoke(point, arm);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Invokes Create ArmInteractionPoint.getSlotCount(ArmBlockEntity) via cached MethodHandle. */
    public static int armPointGetSlotCount(Object point, Object arm) {
        if (point == null || arm == null) {
            return 0;
        }
        java.lang.invoke.MethodHandle mh = ARM_POINT_GET_SLOT_COUNT.get(point.getClass());
        if (mh == null) {
            return 0;
        }
        try {
            return ((Number) mh.invoke(point, arm)).intValue();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Invokes Create ArmBlockEntity.getDistributableAmount(ArmInteractionPoint, int) safely. */
    public static int armGetDistributableAmount(Object arm, Object point, int slot) {
        if (arm == null || point == null) {
            return 0;
        }
        java.lang.invoke.MethodHandle mh = ARM_DISTRIBUTABLE_AMOUNT.get(arm.getClass());
        if (mh == null) {
            return 0;
        }
        try {
            return ((Number) mh.invoke(arm, point, slot)).intValue();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** Returns true when an ArmInteractionPoint class inherits base handler/slot/extract directly. */
    public static boolean isDirectArmInteractionPoint(Class<?> type) {
        return type != null && DIRECT_ARM_POINT_CACHE.get(type);
    }

    /** Returns the Create ArmBlockEntity SelectionMode enum name, or null if unavailable. */
    public static String armSelectionModeName(Object arm) {
        if (arm == null) {
            return null;
        }
        java.lang.invoke.MethodHandle fieldMh = ARM_SELECTION_MODE_FIELD.get(arm.getClass());
        if (fieldMh == null) {
            return null;
        }
        try {
            Object behaviour = fieldMh.invoke(arm);
            if (behaviour == null) {
                return null;
            }
            java.lang.invoke.MethodHandle getMh = SCROLL_OPTION_GET.get(behaviour.getClass());
            if (getMh == null) {
                return null;
            }
            Object val = getMh.invoke(behaviour);
            return val instanceof Enum<?> e ? e.name() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Computes a mixed authoritative epoch fingerprint across all arm inputs, outputs, selection
     * mode, and lastInputIndex, or returns Long.MIN_VALUE when any point or mode is unavailable. */
    public static long computeAuthoritativeArmEpoch(java.util.List<?> inputs,
                                                    java.util.List<?> outputs, Object arm,
                                                    int lastInputIndex) {
        return computeAuthoritativeArmEpoch(inputs, outputs, arm, lastInputIndex, armSelectionModeName(arm));
    }

    /** Computes a mixed authoritative epoch fingerprint using an explicit SelectionMode name. */
    public static long computeAuthoritativeArmEpoch(java.util.List<?> inputs,
                                                    java.util.List<?> outputs, Object arm,
                                                    int lastInputIndex, String modeName) {
        if (modeName == null || inputs == null || inputs.isEmpty() || outputs == null || outputs.isEmpty()) {
            return Long.MIN_VALUE;
        }
        long acc = 0x9E3779B97F4A7C15L ^ (((long) inputs.size()) << 32) ^ outputs.size();
        acc = PrtsInventoryEpoch.mixChildEpoch(acc, modeName.hashCode());
        acc = PrtsInventoryEpoch.mixChildEpoch(acc, lastInputIndex);
        acc = mixArmPointsEpoch(acc, inputs, arm);
        if (acc == Long.MIN_VALUE) {
            return Long.MIN_VALUE;
        }
        acc = PrtsInventoryEpoch.mixChildEpoch(acc, 0x517CC1B727220A95L);
        acc = mixArmPointsEpoch(acc, outputs, arm);
        if (acc == Long.MIN_VALUE) {
            return Long.MIN_VALUE;
        }
        return acc == Long.MIN_VALUE ? 1L : acc;
    }

    private static long mixArmPointsEpoch(long acc, java.util.List<?> points, Object arm) {
        for (int i = 0, n = points.size(); i < n; i++) {
            Object p = points.get(i);
            if (!(p instanceof ArmPointHandlerBridge bridge)
                || !bridge.prts$usesDirectItemHandler()
                || !bridge.prts$isPointValid()) {
                return Long.MIN_VALUE;
            }
            Object handler = bridge.prts$getPointHandler(arm);
            if (!(handler instanceof PrtsInventoryEpoch.EpochTracked et)
                || !et.prts$isEpochAuthoritative()) {
                return Long.MIN_VALUE;
            }
            acc = PrtsInventoryEpoch.mixChildEpoch(acc, et.prts$epochId());
            acc = PrtsInventoryEpoch.mixChildEpoch(acc, et.prts$inventoryEpoch());
        }
        return acc;
    }

    /** Returns true if at least one arm input point is backed by a ready NonEmptyBitmapHandler. */
    public static boolean hasReadyBitmapInput(java.util.List<?> inputs, Object arm) {
        if (inputs == null || inputs.isEmpty()) {
            return false;
        }
        for (int i = 0, n = inputs.size(); i < n; i++) {
            Object p = inputs.get(i);
            if (p instanceof ArmPointHandlerBridge bridge && bridge.prts$usesDirectItemHandler()) {
                Object handler = bridge.prts$getPointHandler(arm);
                if (handler instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp && bmp.prts$bitmapReady()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Finds the first distributable slot on an arm input point, skipping empty slots via bitmap
     * when backed by a ready NonEmptyBitmapHandler. Returns -1 when no distributable slot exists. */
    public static int findFirstDistributableSlot(Object point, Object arm,
                                                 java.util.function.IntUnaryOperator distributableAmount) {
        if (!(point instanceof ArmPointHandlerBridge bridge)) {
            return -1;
        }
        if (bridge.prts$usesDirectItemHandler()) {
            Object handler = bridge.prts$getPointHandler(arm);
            if (handler instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler bmp && bmp.prts$bitmapReady()) {
                if (bmp.prts$nonEmptyCount() == 0) {
                    return -1;
                }
                for (int slot = bmp.prts$nextNonEmptySlot(0);
                     slot >= 0;
                     slot = bmp.prts$nextNonEmptySlot(slot + 1)) {
                    if (distributableAmount.applyAsInt(slot) != 0) {
                        return slot;
                    }
                }
                return -1;
            }
        }
        int slots = bridge.prts$getPointSlotCount(arm);
        for (int slot = 0; slot < slots; slot++) {
            if (distributableAmount.applyAsInt(slot) != 0) {
                return slot;
            }
        }
        return -1;
    }

    private static final ClassValue<java.lang.invoke.MethodHandle> DEPLOYER_GET_EXTRA = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            try {
                java.lang.reflect.Method m = type.getMethod("deployer$getExtra");
                m.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflect(m);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    /** Returns true only when Deployer's deployer$getExtra() is resolved and returns null or an
     * empty Map; returns false (fail-open) if the method is missing or throws. */
    public static boolean isDeployerPanelExtraEmpty(Object panelBehaviour) {
        if (panelBehaviour == null) {
            return false;
        }
        java.lang.invoke.MethodHandle mh = DEPLOYER_GET_EXTRA.get(panelBehaviour.getClass());
        if (mh == null) {
            return false;
        }
        try {
            Object res = mh.invoke(panelBehaviour);
            if (res == null) {
                return true;
            }
            return res instanceof Map<?, ?> m && m.isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Allocates a zero-allocation per-thread single-element context slot. */
    public static ThreadLocal<Object[]> newThreadLocalSlot() {
        return ThreadLocal.withInitial(() -> new Object[1]);
    }

    /** Bridge exposed by PackagerBlockEntity for per-instance locking and worker-safe order reservation. */
    public interface PackagerReservationBridge {

        ReentrantLock prts$packagerLock();

        void prts$reservePendingOrder(long gameTime, int batchCount, java.util.List<ItemStack> items, int[] counts);

        void prts$releasePendingOrder(long gameTime, int batchCount);

        void prts$executeLockedOrderBatch(java.util.List<?> queuedRequests);

        default Object prts$targetInventoryMutex() {
            return null;
        }
    }

    /** Bridge exposed by PackagerItemHandler to share its owning PackagerBlockEntity lock. */
    public interface PackagerHandlerLockBridge {

        PackagerReservationBridge prts$packagerBridge();
    }

    /** Bridge exposed by shared multi-block inventory wrappers for atomic simulate-and-extract locking. */
    public interface InventoryMutexBridge {

        Object prts$inventoryMutex();
    }

    /** Bridge exposed by proxy inventory block entities to refresh wrapped capabilities when an
     * observed target inventory changes or invalidates without a neighbor block update. */
    public interface ConnectedInventoryRefreshBridge {

        void prts$onObservedInventoryRefreshed();
    }

    /** Thread-local nested lock tracker that defers cross-instance neighbor callbacks until the
     * outermost lock on the current thread has been released, eliminating ABBA deadlocks. */
    public static final class LockCallbackDeferral {

        private static final int MAX_DEFERRED = 256;
        private static final ThreadLocal<State> STATE = ThreadLocal.withInitial(State::new);

        private LockCallbackDeferral() {
        }

        private static final class DeferredEntry {
            final Runnable task;
            final Runnable onDiscard;

            DeferredEntry(Runnable task, Runnable onDiscard) {
                this.task = task;
                this.onDiscard = onDiscard;
            }
        }

        private static final class State {
            int depth;
            boolean draining;
            ArrayList<DeferredEntry> postUnlock;
        }

        /** Records entry into a lock scope that may trigger cross-instance neighbor callbacks. */
        public static void enter() {
            STATE.get().depth++;
        }

        /** Returns true when the current thread already holds at least one tracked lock. */
        public static boolean hasOuterLock() {
            return STATE.get().depth > 0;
        }

        /** Returns the current nesting depth for diagnostic tests. */
        public static int currentDepth() {
            return STATE.get().depth;
        }

        /** Queues a callback to run on this thread once the outermost tracked lock is released. */
        public static boolean defer(Runnable task) {
            return defer(task, null);
        }

        /** Queues a callback with an optional cleanup hook invoked if the queue aborts early. */
        public static boolean defer(Runnable task, Runnable onDiscard) {
            if (task == null) {
                return false;
            }
            State state = STATE.get();
            if (state.postUnlock == null) {
                state.postUnlock = new ArrayList<>(4);
            }
            if (state.postUnlock.size() >= MAX_DEFERRED) {
                if (onDiscard != null) {
                    try {
                        onDiscard.run();
                    } catch (Throwable ignored) {
                    }
                }
                return false;
            }
            state.postUnlock.add(new DeferredEntry(task, onDiscard));
            return true;
        }

        /** Deduplicates a deferred callback with an AtomicBoolean latch that always resets on run or discard. */
        public static boolean deferFlagReset(AtomicBoolean latch, Runnable body) {
            if (latch == null || body == null || !latch.compareAndSet(false, true)) {
                return false;
            }
            return defer(() -> {
                latch.set(false);
                body.run();
            }, () -> latch.set(false));
        }

        /** Records exit after a lock has been released and drains deferred callbacks at depth zero. */
        public static void exitAndDrain() {
            State state = STATE.get();
            if (state.depth > 0) {
                state.depth--;
            }
            if (state.depth != 0 || state.draining || state.postUnlock == null || state.postUnlock.isEmpty()) {
                return;
            }
            state.draining = true;
            Throwable signal = null;
            try {
                int executed = 0;
                for (int i = 0; i < state.postUnlock.size() && executed < MAX_DEFERRED; i++) {
                    DeferredEntry entry = state.postUnlock.get(i);
                    state.postUnlock.set(i, null);
                    if (entry == null || entry.task == null) {
                        continue;
                    }
                    executed++;
                    try {
                        entry.task.run();
                    } catch (Throwable thrown) {
                        if (isKernelControlSignal(thrown)) {
                            if (signal == null) {
                                signal = thrown;
                            }
                            break;
                        }
                    }
                }
            } finally {
                for (int i = 0; i < state.postUnlock.size(); i++) {
                    DeferredEntry remaining = state.postUnlock.get(i);
                    if (remaining != null && remaining.onDiscard != null) {
                        try {
                            remaining.onDiscard.run();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                state.postUnlock.clear();
                state.draining = false;
            }
            if (signal instanceof Error err) {
                throw err;
            }
            if (signal instanceof RuntimeException re) {
                throw re;
            }
        }

        private static boolean isKernelControlSignal(Throwable thrown) {
            if (thrown instanceof Error) {
                return true;
            }
            Throwable cur = thrown;
            for (int i = 0; i < 8 && cur != null; i++) {
                String name = cur.getClass().getName();
                if (name.endsWith("CrossIslandWriteException") || name.endsWith("ColdChunkPendingSignal")) {
                    return true;
                }
                cur = cur.getCause();
            }
            return false;
        }
    }

    /** Returns a lock-free Random subclass delegating all calls to ThreadLocalRandom.current(). */
    public static Random threadLocalRandomProxy() {
        return THREAD_LOCAL_RANDOM_PROXY;
    }

    /** Creates an idempotent copy-on-write Long2ObjectMap with lock-free reads and safe snapshot iteration. */
    @SuppressWarnings("unchecked")
    public static <V> CopyOnWriteLong2ObjectMap<V> newCopyOnWriteLong2ObjectMap(Map<Long, ? extends V> initial) {
        if (initial instanceof CopyOnWriteLong2ObjectMap<?> existing) {
            return (CopyOnWriteLong2ObjectMap<V>) existing;
        }
        return new CopyOnWriteLong2ObjectMap<>(initial);
    }

    /** Creates an idempotent copy-on-write Object2IntMap supporting atomic whole-map snapshot replacement. */
    @SuppressWarnings("unchecked")
    public static <K> CopyOnWriteObject2IntMap<K> newCopyOnWriteObject2IntMap(Object2IntMap<? extends K> initial) {
        if (initial instanceof CopyOnWriteObject2IntMap<?> existing) {
            return (CopyOnWriteObject2IntMap<K>) existing;
        }
        return new CopyOnWriteObject2IntMap<>(initial);
    }

    /** Creates an idempotent ConcurrentHashMap-backed Int2ObjectMap for concurrent primitive-keyed tables. */
    @SuppressWarnings("unchecked")
    public static <V> Int2ObjectMap<V> newConcurrentInt2ObjectMap(Int2ObjectMap<? extends V> initial) {
        if (initial instanceof ConcurrentInt2ObjectMap<?> existing) {
            return (Int2ObjectMap<V>) existing;
        }
        return new ConcurrentInt2ObjectMap<>(initial);
    }

    /** Creates an idempotent ConcurrentHashMap whose inner Collection values are always CopyOnWriteArrayList. */
    @SuppressWarnings("unchecked")
    public static <K, E> ConcurrentCollectionMap<K, E> newConcurrentCollectionMap(
        Map<? extends K, ? extends Collection<E>> initial, Object leafLock) {
        if (initial instanceof ConcurrentCollectionMap<?, ?> existing) {
            return (ConcurrentCollectionMap<K, E>) existing;
        }
        return new ConcurrentCollectionMap<>(initial, leafLock);
    }

    /** Creates an idempotent ConcurrentInt2ObjectMap whose inner Collection values are always CopyOnWriteArrayList. */
    @SuppressWarnings("unchecked")
    public static <E> Int2ObjectMap<Collection<E>> newConcurrentInt2ObjectCollectionMap(
        Int2ObjectMap<? extends Collection<E>> initial) {
        if (initial instanceof ConcurrentInt2ObjectCollectionMap<?> existing) {
            return (Int2ObjectMap<Collection<E>>) existing;
        }
        return new ConcurrentInt2ObjectCollectionMap<>(initial);
    }

    /** Creates an idempotent synchronized TreeMap whose view methods return thread-safe snapshots. */
    @SuppressWarnings("unchecked")
    public static <K, V> SynchronizedSnapshotTreeMap<K, V> newSynchronizedSnapshotTreeMap(
        Map<? extends K, ? extends V> initial) {
        if (initial instanceof SynchronizedSnapshotTreeMap<?, ?> existing) {
            return (SynchronizedSnapshotTreeMap<K, V>) existing;
        }
        return new SynchronizedSnapshotTreeMap<>(initial);
    }

    /** Creates an idempotent ConcurrentHashMap whose containsValue short-circuits in O(1) when empty. */
    @SuppressWarnings("unchecked")
    public static <K, V> ConcurrentHashMap<K, V> newFastEmptyConcurrentMap(Map<? extends K, ? extends V> initial) {
        if (initial instanceof FastEmptyConcurrentMap<?, ?> existing) {
            return (FastEmptyConcurrentMap<K, V>) existing;
        }
        FastEmptyConcurrentMap<K, V> map = new FastEmptyConcurrentMap<>();
        if (initial != null && !initial.isEmpty()) {
            map.putAll(initial);
        }
        return map;
    }

    /** Atomically registers an open request token across type, citizen, and reverse-lookup maps. */
    public static void addBuildingRequest(
        Object leafLock,
        Map<Object, Collection<Object>> openByType,
        Map<Integer, Collection<Object>> openByCitizen,
        Map<Object, Integer> citizensByRequest,
        int citizenId,
        Object requestToken,
        Object requestedType) {
        synchronized (leafLock) {
            openByType.computeIfAbsent(requestedType, k -> new CopyOnWriteArrayList<>()).add(requestToken);
            citizensByRequest.put(requestToken, citizenId);
            openByCitizen.computeIfAbsent(citizenId, k -> new CopyOnWriteArrayList<>()).add(requestToken);
        }
    }

    /** Atomically removes an accepted completed request token; returns false if the token was absent. */
    public static boolean acceptCompletedBuildingRequest(
        Object leafLock,
        Map<Integer, Collection<Object>> completedByCitizen,
        int citizenId,
        Object token) {
        synchronized (leafLock) {
            Collection<Object> list = completedByCitizen.get(citizenId);
            if (list == null || !list.remove(token)) {
                return false;
            }
            if (list.isEmpty()) {
                completedByCitizen.remove(citizenId);
            }
            return true;
        }
    }

    /** Atomically transitions an open request to completed (if citizenId >= 0) and returns the owning citizen ID or null. */
    public static Integer completeBuildingRequest(
        Object leafLock,
        Map<Object, Collection<Object>> openByType,
        Map<Integer, Collection<Object>> openByCitizen,
        Map<Integer, Collection<Object>> completedByCitizen,
        Map<Object, Integer> citizensByRequest,
        Object requestToken,
        Object requestedType) {
        synchronized (leafLock) {
            Integer citizenId = citizensByRequest.remove(requestToken);
            if (citizenId == null) {
                return null;
            }
            removeTokenAndPrune(openByCitizen, citizenId, requestToken);
            if (requestedType != null) {
                removeTokenAndPrune(openByType, requestedType, requestToken);
            }
            if (citizenId >= 0) {
                completedByCitizen.computeIfAbsent(citizenId, k -> new CopyOnWriteArrayList<>()).add(requestToken);
            }
            return citizenId;
        }
    }

    /** Atomically removes a cancelled open request from building maps and returns the owning citizen ID or null. */
    public static Integer cancelBuildingRequest(
        Object leafLock,
        Map<Object, Collection<Object>> openByType,
        Map<Integer, Collection<Object>> openByCitizen,
        Map<Object, Integer> citizensByRequest,
        Object requestToken,
        Object requestedType) {
        synchronized (leafLock) {
            Integer citizenId = citizensByRequest.remove(requestToken);
            if (citizenId == null) {
                return null;
            }
            removeTokenAndPrune(openByCitizen, citizenId, requestToken);
            if (requestedType != null) {
                removeTokenAndPrune(openByType, requestedType, requestToken);
            }
            return citizenId;
        }
    }

    /** Atomically migrates a building-owned (-1) open or completed request token to a specific citizen. */
    public static void moveBuildingRequestToCitizen(
        Object leafLock,
        Int2ObjectMap<Collection<Object>> openByCitizen,
        Int2ObjectMap<Collection<Object>> completedByCitizen,
        Object2IntMap<Object> citizenByOpenRequest,
        int citizenId,
        Object requestToken) {
        synchronized (leafLock) {
            if (citizenByOpenRequest.getOrDefault(requestToken, Integer.MAX_VALUE) == -1) {
                citizenByOpenRequest.removeInt(requestToken);
                citizenByOpenRequest.put(requestToken, citizenId);
                removeTokenAndPrune(openByCitizen, -1, requestToken);
                openByCitizen.computeIfAbsent(citizenId, k -> new CopyOnWriteArrayList<>()).add(requestToken);
            }
            Collection<Object> completedBuilding = completedByCitizen.get(-1);
            if (completedBuilding != null && completedBuilding.remove(requestToken)) {
                if (completedBuilding.isEmpty()) {
                    completedByCitizen.remove(-1);
                }
                completedByCitizen.computeIfAbsent(citizenId, k -> new CopyOnWriteArrayList<>()).add(requestToken);
            }
        }
    }

    private static <K> void removeTokenAndPrune(Map<K, Collection<Object>> map, K key, Object token) {
        Collection<Object> list = map.get(key);
        if (list != null) {
            list.remove(token);
            if (list.isEmpty()) {
                map.remove(key);
            }
        }
    }

    private static <E> Collection<E> toCopyOnWrite(Collection<E> source) {
        if (source == null) {
            return null;
        }
        if (source instanceof CopyOnWriteArrayList<E>) {
            return source;
        }
        return new CopyOnWriteArrayList<>(source);
    }

    /** Lock-free Random proxy preserving the java.util.Random field descriptor without CAS contention. */
    public static final class ThreadLocalRandomProxy extends Random {

        private static final long serialVersionUID = 1L;

        public ThreadLocalRandomProxy() {
            super(0L);
        }

        @Override
        public void setSeed(long seed) {
            // Deliberately no-op; ThreadLocalRandom manages per-thread seeds without shared state.
        }

        @Override
        protected int next(int bits) {
            return ThreadLocalRandom.current().nextInt() >>> (32 - bits);
        }

        @Override
        public void nextBytes(byte[] bytes) {
            ThreadLocalRandom.current().nextBytes(bytes);
        }

        @Override
        public int nextInt() {
            return ThreadLocalRandom.current().nextInt();
        }

        @Override
        public int nextInt(int bound) {
            return ThreadLocalRandom.current().nextInt(bound);
        }

        @Override
        public int nextInt(int origin, int bound) {
            return ThreadLocalRandom.current().nextInt(origin, bound);
        }

        @Override
        public long nextLong() {
            return ThreadLocalRandom.current().nextLong();
        }

        @Override
        public boolean nextBoolean() {
            return ThreadLocalRandom.current().nextBoolean();
        }

        @Override
        public float nextFloat() {
            return ThreadLocalRandom.current().nextFloat();
        }

        @Override
        public double nextDouble() {
            return ThreadLocalRandom.current().nextDouble();
        }

        @Override
        public double nextGaussian() {
            return ThreadLocalRandom.current().nextGaussian();
        }
    }

    /** Copy-on-write Long2ObjectMap for read-heavy claim tables requiring the Long2ObjectMap descriptor. */
    public static final class CopyOnWriteLong2ObjectMap<V> extends AbstractLong2ObjectMap<V> {

        private volatile Long2ObjectOpenHashMap<V> snapshot;

        public CopyOnWriteLong2ObjectMap(Map<Long, ? extends V> initial) {
            Long2ObjectOpenHashMap<V> map = new Long2ObjectOpenHashMap<>();
            if (initial != null && !initial.isEmpty()) {
                if (initial instanceof Long2ObjectMap<? extends V> longMap) {
                    map.putAll(longMap);
                } else {
                    map.putAll(initial);
                }
            }
            this.snapshot = map;
        }

        @Override
        public V get(long key) {
            Long2ObjectOpenHashMap<V> cur = this.snapshot;
            V v = cur.get(key);
            return v != null ? v : this.defRetValue;
        }

        @Override
        public V getOrDefault(long key, V defaultValue) {
            return this.snapshot.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean containsKey(long key) {
            return this.snapshot.containsKey(key);
        }

        @Override
        public int size() {
            return this.snapshot.size();
        }

        @Override
        public boolean isEmpty() {
            return this.snapshot.isEmpty();
        }

        @Override
        public synchronized V put(long key, V value) {
            Long2ObjectOpenHashMap<V> next = this.snapshot.clone();
            V prev = next.put(key, value);
            this.snapshot = next;
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public synchronized V remove(long key) {
            Long2ObjectOpenHashMap<V> cur = this.snapshot;
            if (!cur.containsKey(key)) {
                return this.defRetValue;
            }
            Long2ObjectOpenHashMap<V> next = cur.clone();
            V prev = next.remove(key);
            this.snapshot = next;
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public synchronized void putAll(Map<? extends Long, ? extends V> m) {
            if (m == null || m.isEmpty()) {
                return;
            }
            Long2ObjectOpenHashMap<V> next = this.snapshot.clone();
            next.putAll(m);
            this.snapshot = next;
        }

        @Override
        public synchronized void clear() {
            if (this.snapshot.isEmpty()) {
                return;
            }
            this.snapshot = new Long2ObjectOpenHashMap<>();
        }

        @Override
        public ObjectSet<Long2ObjectMap.Entry<V>> long2ObjectEntrySet() {
            return this.snapshot.long2ObjectEntrySet();
        }
    }

    /** Copy-on-write Object2IntMap allowing lock-free readers and atomic whole-snapshot publication. */
    public static final class CopyOnWriteObject2IntMap<K> extends AbstractObject2IntMap<K> {

        private volatile Object2IntOpenHashMap<K> snapshot;

        public CopyOnWriteObject2IntMap(Object2IntMap<? extends K> initial) {
            Object2IntOpenHashMap<K> map = new Object2IntOpenHashMap<>();
            if (initial != null && !initial.isEmpty()) {
                map.putAll(initial);
            }
            this.snapshot = map;
        }

        /** Atomically publishes a freshly built immutable snapshot map for lock-free readers. */
        public void replaceSnapshot(Object2IntOpenHashMap<K> next) {
            this.snapshot = next != null ? next : new Object2IntOpenHashMap<>();
        }

        @Override
        public Integer get(Object key) {
            Object2IntOpenHashMap<K> cur = this.snapshot;
            return cur.containsKey(key) ? Integer.valueOf(cur.getInt(key)) : null;
        }

        @Override
        public int getInt(Object key) {
            Object2IntOpenHashMap<K> cur = this.snapshot;
            return cur.containsKey(key) ? cur.getInt(key) : this.defRetValue;
        }

        @Override
        public int getOrDefault(Object key, int defaultValue) {
            return this.snapshot.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean containsKey(Object key) {
            return this.snapshot.containsKey(key);
        }

        @Override
        public int size() {
            return this.snapshot.size();
        }

        @Override
        public boolean isEmpty() {
            return this.snapshot.isEmpty();
        }

        @Override
        public synchronized int put(K key, int value) {
            Object2IntOpenHashMap<K> next = this.snapshot.clone();
            int prev = next.put(key, value);
            this.snapshot = next;
            return prev;
        }

        @Override
        public synchronized Integer put(K key, Integer value) {
            Object2IntOpenHashMap<K> cur = this.snapshot;
            boolean existed = cur.containsKey(key);
            int prev = existed ? cur.getInt(key) : 0;
            Object2IntOpenHashMap<K> next = cur.clone();
            next.put(key, value.intValue());
            this.snapshot = next;
            return existed ? Integer.valueOf(prev) : null;
        }

        @Override
        public synchronized int removeInt(Object key) {
            Object2IntOpenHashMap<K> cur = this.snapshot;
            if (!cur.containsKey(key)) {
                return this.defRetValue;
            }
            Object2IntOpenHashMap<K> next = cur.clone();
            int prev = next.removeInt(key);
            this.snapshot = next;
            return prev;
        }

        @Override
        public synchronized Integer remove(Object key) {
            Object2IntOpenHashMap<K> cur = this.snapshot;
            if (!cur.containsKey(key)) {
                return null;
            }
            Object2IntOpenHashMap<K> next = cur.clone();
            int prev = next.removeInt(key);
            this.snapshot = next;
            return Integer.valueOf(prev);
        }

        @Override
        public synchronized void putAll(Map<? extends K, ? extends Integer> m) {
            if (m == null || m.isEmpty()) {
                return;
            }
            Object2IntOpenHashMap<K> next = this.snapshot.clone();
            next.putAll(m);
            this.snapshot = next;
        }

        @Override
        public synchronized void clear() {
            if (this.snapshot.isEmpty()) {
                return;
            }
            this.snapshot = new Object2IntOpenHashMap<>();
        }

        @Override
        public ObjectSet<Object2IntMap.Entry<K>> object2IntEntrySet() {
            return this.snapshot.object2IntEntrySet();
        }
    }

    /** ConcurrentHashMap-backed Int2ObjectMap for building request data stores. */
    private static class ConcurrentInt2ObjectMap<V> extends AbstractInt2ObjectMap<V> {

        protected final ConcurrentHashMap<Integer, V> delegate = new ConcurrentHashMap<>();

        ConcurrentInt2ObjectMap(Int2ObjectMap<? extends V> initial) {
            if (initial != null && !initial.isEmpty()) {
                for (Int2ObjectMap.Entry<? extends V> e : initial.int2ObjectEntrySet()) {
                    if (e.getValue() != null) {
                        this.delegate.put(e.getIntKey(), e.getValue());
                    }
                }
            }
        }

        @Override
        public V get(int key) {
            V v = this.delegate.get(key);
            return v != null ? v : this.defRetValue;
        }

        @Override
        public V getOrDefault(int key, V defaultValue) {
            return this.delegate.getOrDefault(key, defaultValue);
        }

        @Override
        public V getOrDefault(Object key, V defaultValue) {
            return key instanceof Integer k ? this.delegate.getOrDefault(k, defaultValue) : defaultValue;
        }

        @Override
        public V put(int key, V value) {
            if (value == null) {
                V prev = this.delegate.remove(key);
                return prev != null ? prev : this.defRetValue;
            }
            V prev = this.delegate.put(key, value);
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public V putIfAbsent(int key, V value) {
            if (value == null) {
                return get(key);
            }
            V prev = this.delegate.putIfAbsent(key, value);
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public V putIfAbsent(Integer key, V value) {
            if (value == null) {
                return this.delegate.get(key);
            }
            return this.delegate.putIfAbsent(key, value);
        }

        @Override
        public V computeIfAbsent(int key, IntFunction<? extends V> mappingFunction) {
            return this.delegate.computeIfAbsent(key, k -> mappingFunction.apply(k));
        }

        @Override
        public V computeIfAbsent(int key, Int2ObjectFunction<? extends V> mappingFunction) {
            return this.delegate.computeIfAbsent(key, k -> mappingFunction.containsKey(k) ? mappingFunction.get(k) : null);
        }

        @Override
        public V computeIfAbsentPartial(int key, Int2ObjectFunction<? extends V> mappingFunction) {
            return computeIfAbsent(key, mappingFunction);
        }

        @Override
        public V computeIfAbsent(Integer key, Function<? super Integer, ? extends V> mappingFunction) {
            return this.delegate.computeIfAbsent(key, mappingFunction);
        }

        @Override
        public V computeIfPresent(int key, BiFunction<? super Integer, ? super V, ? extends V> remappingFunction) {
            return this.delegate.computeIfPresent(key, remappingFunction);
        }

        @Override
        public V computeIfPresent(Integer key, BiFunction<? super Integer, ? super V, ? extends V> remappingFunction) {
            return this.delegate.computeIfPresent(key, remappingFunction);
        }

        @Override
        public V compute(int key, BiFunction<? super Integer, ? super V, ? extends V> remappingFunction) {
            return this.delegate.compute(key, remappingFunction);
        }

        @Override
        public V compute(Integer key, BiFunction<? super Integer, ? super V, ? extends V> remappingFunction) {
            return this.delegate.compute(key, remappingFunction);
        }

        @Override
        public V merge(int key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
            return this.delegate.merge(key, value, remappingFunction);
        }

        @Override
        public V merge(Integer key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
            return this.delegate.merge(key, value, remappingFunction);
        }

        @Override
        public V replace(int key, V value) {
            return value == null ? this.delegate.remove(key) : this.delegate.replace(key, value);
        }

        @Override
        public boolean replace(int key, V oldValue, V newValue) {
            return oldValue != null && newValue != null && this.delegate.replace(key, oldValue, newValue);
        }

        @Override
        public V remove(int key) {
            V prev = this.delegate.remove(key);
            return prev != null ? prev : this.defRetValue;
        }

        @Override
        public boolean remove(Object key, Object value) {
            return key instanceof Integer k && value != null && this.delegate.remove(k, value);
        }

        @Override
        public boolean containsKey(int key) {
            return this.delegate.containsKey(key);
        }

        @Override
        public int size() {
            return this.delegate.size();
        }

        @Override
        public void clear() {
            this.delegate.clear();
        }

        @Override
        public ObjectSet<Entry<V>> int2ObjectEntrySet() {
            return new AbstractObjectSet<>() {
                @Override
                public ObjectIterator<Entry<V>> iterator() {
                    Iterator<Map.Entry<Integer, V>> it = delegate.entrySet().iterator();
                    return new ObjectIterator<>() {
                        @Override
                        public boolean hasNext() {
                            return it.hasNext();
                        }

                        @Override
                        public Entry<V> next() {
                            Map.Entry<Integer, V> e = it.next();
                            return new BasicEntry<>(e.getKey(), e.getValue());
                        }

                        @Override
                        public void remove() {
                            it.remove();
                        }
                    };
                }

                @Override
                public int size() {
                    return delegate.size();
                }
            };
        }
    }

    /** ConcurrentHashMap that upgrades any inserted Collection value to a CopyOnWriteArrayList. */
    public static final class ConcurrentCollectionMap<K, E>
        extends ConcurrentHashMap<K, Collection<E>> implements LeafLockHolder {

        private final Object leafLock;

        public ConcurrentCollectionMap(Map<? extends K, ? extends Collection<E>> initial, Object leafLock) {
            this.leafLock = leafLock != null ? leafLock : new Object();
            if (initial != null && !initial.isEmpty()) {
                for (Map.Entry<? extends K, ? extends Collection<E>> e : initial.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        super.put(e.getKey(), toCopyOnWrite(e.getValue()));
                    }
                }
            }
        }

        @Override
        public Object prts$leafLock() {
            return this.leafLock;
        }

        @Override
        public Collection<E> put(K key, Collection<E> value) {
            return super.put(key, toCopyOnWrite(value));
        }

        @Override
        public Collection<E> putIfAbsent(K key, Collection<E> value) {
            return super.putIfAbsent(key, toCopyOnWrite(value));
        }

        @Override
        public void putAll(Map<? extends K, ? extends Collection<E>> m) {
            if (m == null || m.isEmpty()) {
                return;
            }
            for (Map.Entry<? extends K, ? extends Collection<E>> e : m.entrySet()) {
                super.put(e.getKey(), toCopyOnWrite(e.getValue()));
            }
        }

        @Override
        public Collection<E> replace(K key, Collection<E> value) {
            return super.replace(key, toCopyOnWrite(value));
        }

        @Override
        public boolean replace(K key, Collection<E> oldValue, Collection<E> newValue) {
            return super.replace(key, oldValue, toCopyOnWrite(newValue));
        }

        @Override
        public Collection<E> computeIfAbsent(K key, Function<? super K, ? extends Collection<E>> mappingFunction) {
            return super.computeIfAbsent(key, k -> toCopyOnWrite(mappingFunction.apply(k)));
        }

        @Override
        public Collection<E> computeIfPresent(
            K key, BiFunction<? super K, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return super.computeIfPresent(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> compute(
            K key, BiFunction<? super K, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return super.compute(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> merge(
            K key,
            Collection<E> value,
            BiFunction<? super Collection<E>, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return super.merge(key, toCopyOnWrite(value), (a, b) -> toCopyOnWrite(remappingFunction.apply(a, b)));
        }
    }

    /** ConcurrentInt2ObjectMap that upgrades any inserted Collection value to a CopyOnWriteArrayList. */
    private static final class ConcurrentInt2ObjectCollectionMap<E> extends ConcurrentInt2ObjectMap<Collection<E>> {

        ConcurrentInt2ObjectCollectionMap(Int2ObjectMap<? extends Collection<E>> initial) {
            super(null);
            if (initial != null && !initial.isEmpty()) {
                for (Int2ObjectMap.Entry<? extends Collection<E>> e : initial.int2ObjectEntrySet()) {
                    if (e.getValue() != null) {
                        this.delegate.put(e.getIntKey(), toCopyOnWrite(e.getValue()));
                    }
                }
            }
        }

        @Override
        public Collection<E> put(int key, Collection<E> value) {
            return super.put(key, toCopyOnWrite(value));
        }

        @Override
        public Collection<E> put(Integer key, Collection<E> value) {
            return super.put(key.intValue(), toCopyOnWrite(value));
        }

        @Override
        public Collection<E> putIfAbsent(int key, Collection<E> value) {
            return super.putIfAbsent(key, toCopyOnWrite(value));
        }

        @Override
        public Collection<E> putIfAbsent(Integer key, Collection<E> value) {
            return super.putIfAbsent(key, toCopyOnWrite(value));
        }

        @Override
        public Collection<E> computeIfAbsent(int key, IntFunction<? extends Collection<E>> mappingFunction) {
            return this.delegate.computeIfAbsent(key, k -> toCopyOnWrite(mappingFunction.apply(k)));
        }

        @Override
        public Collection<E> computeIfAbsent(int key, Int2ObjectFunction<? extends Collection<E>> mappingFunction) {
            return this.delegate.computeIfAbsent(
                key, k -> mappingFunction.containsKey(k) ? toCopyOnWrite(mappingFunction.get(k)) : null);
        }

        @Override
        public Collection<E> computeIfAbsentPartial(
            int key, Int2ObjectFunction<? extends Collection<E>> mappingFunction) {
            return computeIfAbsent(key, mappingFunction);
        }

        @Override
        public Collection<E> computeIfAbsent(
            Integer key, Function<? super Integer, ? extends Collection<E>> mappingFunction) {
            return this.delegate.computeIfAbsent(key, k -> toCopyOnWrite(mappingFunction.apply(k)));
        }

        @Override
        public Collection<E> computeIfPresent(
            int key,
            BiFunction<? super Integer, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.computeIfPresent(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> computeIfPresent(
            Integer key,
            BiFunction<? super Integer, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.computeIfPresent(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> compute(
            int key,
            BiFunction<? super Integer, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.compute(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> compute(
            Integer key,
            BiFunction<? super Integer, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.compute(key, (k, v) -> toCopyOnWrite(remappingFunction.apply(k, v)));
        }

        @Override
        public Collection<E> merge(
            int key,
            Collection<E> value,
            BiFunction<? super Collection<E>, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.merge(
                key, toCopyOnWrite(value), (a, b) -> toCopyOnWrite(remappingFunction.apply(a, b)));
        }

        @Override
        public Collection<E> merge(
            Integer key,
            Collection<E> value,
            BiFunction<? super Collection<E>, ? super Collection<E>, ? extends Collection<E>> remappingFunction) {
            return this.delegate.merge(
                key, toCopyOnWrite(value), (a, b) -> toCopyOnWrite(remappingFunction.apply(a, b)));
        }

        @Override
        public Collection<E> replace(int key, Collection<E> value) {
            return super.replace(key, toCopyOnWrite(value));
        }

        @Override
        public boolean replace(int key, Collection<E> oldValue, Collection<E> newValue) {
            return super.replace(key, oldValue, toCopyOnWrite(newValue));
        }

        @Override
        public void putAll(Map<? extends Integer, ? extends Collection<E>> m) {
            if (m == null || m.isEmpty()) {
                return;
            }
            for (Map.Entry<? extends Integer, ? extends Collection<E>> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    this.delegate.put(e.getKey(), toCopyOnWrite(e.getValue()));
                }
            }
        }
    }

    /** Synchronized TreeMap preserving the TreeMap descriptor while returning snapshot collections for iteration. */
    public static final class SynchronizedSnapshotTreeMap<K, V> extends TreeMap<K, V> {

        private static final long serialVersionUID = 1L;

        public SynchronizedSnapshotTreeMap(Map<? extends K, ? extends V> initial) {
            super();
            if (initial != null && !initial.isEmpty()) {
                super.putAll(initial);
            }
        }

        @Override
        public synchronized int size() {
            return super.size();
        }

        @Override
        public synchronized boolean isEmpty() {
            return super.isEmpty();
        }

        @Override
        public synchronized boolean containsKey(Object key) {
            return super.containsKey(key);
        }

        @Override
        public synchronized boolean containsValue(Object value) {
            return super.containsValue(value);
        }

        @Override
        public synchronized V get(Object key) {
            return super.get(key);
        }

        @Override
        public synchronized V getOrDefault(Object key, V defaultValue) {
            return super.getOrDefault(key, defaultValue);
        }

        @Override
        public synchronized V put(K key, V value) {
            return super.put(key, value);
        }

        @Override
        public synchronized V putIfAbsent(K key, V value) {
            return super.putIfAbsent(key, value);
        }

        @Override
        public synchronized void putAll(Map<? extends K, ? extends V> map) {
            super.putAll(map);
        }

        @Override
        public synchronized V remove(Object key) {
            return super.remove(key);
        }

        @Override
        public synchronized boolean remove(Object key, Object value) {
            return super.remove(key, value);
        }

        @Override
        public synchronized void clear() {
            super.clear();
        }

        @Override
        public synchronized V replace(K key, V value) {
            return super.replace(key, value);
        }

        @Override
        public synchronized boolean replace(K key, V oldValue, V newValue) {
            return super.replace(key, oldValue, newValue);
        }

        @Override
        public synchronized V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
            return super.computeIfAbsent(key, mappingFunction);
        }

        @Override
        public synchronized V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return super.computeIfPresent(key, remappingFunction);
        }

        @Override
        public synchronized V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return super.compute(key, remappingFunction);
        }

        @Override
        public synchronized V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
            return super.merge(key, value, remappingFunction);
        }

        @Override
        public synchronized K firstKey() {
            return super.firstKey();
        }

        @Override
        public synchronized K lastKey() {
            return super.lastKey();
        }

        @Override
        public synchronized Map.Entry<K, V> firstEntry() {
            Map.Entry<K, V> e = super.firstEntry();
            return e == null ? null : new AbstractMap.SimpleImmutableEntry<>(e.getKey(), e.getValue());
        }

        @Override
        public synchronized Map.Entry<K, V> lastEntry() {
            Map.Entry<K, V> e = super.lastEntry();
            return e == null ? null : new AbstractMap.SimpleImmutableEntry<>(e.getKey(), e.getValue());
        }

        @Override
        public synchronized Set<K> keySet() {
            return new LinkedHashSet<>(super.keySet());
        }

        @Override
        public synchronized Collection<V> values() {
            return new ArrayList<>(super.values());
        }

        @Override
        public synchronized Set<Map.Entry<K, V>> entrySet() {
            Set<Map.Entry<K, V>> snap = new LinkedHashSet<>(super.size() + 1);
            for (Map.Entry<K, V> e : super.entrySet()) {
                snap.add(new AbstractMap.SimpleImmutableEntry<>(e.getKey(), e.getValue()));
            }
            return snap;
        }

        @Override
        public synchronized void forEach(BiConsumer<? super K, ? super V> action) {
            super.forEach(action);
        }

        @Override
        public synchronized Comparator<? super K> comparator() {
            return super.comparator();
        }

        @Override
        public synchronized NavigableSet<K> navigableKeySet() {
            return new TreeMap<>(this).navigableKeySet();
        }

        @Override
        public synchronized NavigableMap<K, V> descendingMap() {
            return new TreeMap<>(this).descendingMap();
        }

        @Override
        public synchronized SortedMap<K, V> subMap(K fromKey, K toKey) {
            return new TreeMap<>(super.subMap(fromKey, toKey));
        }

        @Override
        public synchronized boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public synchronized int hashCode() {
            return super.hashCode();
        }

        @Override
        public synchronized String toString() {
            return super.toString();
        }
    }

    /** ConcurrentHashMap with O(1) containsValue fast path when empty. */
    public static final class FastEmptyConcurrentMap<K, V> extends ConcurrentHashMap<K, V> {

        @Override
        public boolean containsValue(Object value) {
            if (isEmpty() || value == null) {
                return false;
            }
            return super.containsValue(value);
        }
    }

    /** Bridge implemented by a colony request manager to expose its reentrant per-colony lock. */
    public interface ColonyRequestLockBridge {
        ReentrantLock prts$colonyRequestLock();
    }

    private static final ClassValue<java.lang.invoke.MethodHandle> JOB_GET_COLONY = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            try {
                java.lang.reflect.Method m = type.getMethod("getColony");
                m.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflect(m);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    private static final ClassValue<java.lang.invoke.MethodHandle> COLONY_GET_REQ_MGR = new ClassValue<>() {
        @Override
        protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
            try {
                java.lang.reflect.Method m = type.getMethod("getRequestManager");
                m.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflect(m);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    /** Resolves the per-colony reentrant request lock for a MineColonies job instance, or null. */
    public static ReentrantLock resolveJobColonyRequestLock(Object job) {
        if (job == null) {
            return null;
        }
        java.lang.invoke.MethodHandle getColony = JOB_GET_COLONY.get(job.getClass());
        if (getColony == null) {
            return null;
        }
        try {
            Object colony = getColony.invoke(job);
            if (colony == null) {
                return null;
            }
            java.lang.invoke.MethodHandle getReqMgr = COLONY_GET_REQ_MGR.get(colony.getClass());
            if (getReqMgr == null) {
                return null;
            }
            Object mgr = getReqMgr.invoke(colony);
            return mgr instanceof ColonyRequestLockBridge bridge ? bridge.prts$colonyRequestLock() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Idempotently upgrades a LinkedList into a descriptor-preserving synchronized snapshot list. */
    @SuppressWarnings("unchecked")
    public static <E> LinkedList<E> newSynchronizedLinkedList(Collection<E> initial) {
        if (initial instanceof SynchronizedSnapshotLinkedList<?> existing) {
            return (LinkedList<E>) existing;
        }
        SynchronizedSnapshotLinkedList<E> list = new SynchronizedSnapshotLinkedList<>();
        if (initial != null && !initial.isEmpty()) {
            list.addAll(initial);
        }
        return list;
    }

    /** Idempotently upgrades a List into an ArrayList-compatible synchronized snapshot list. */
    @SuppressWarnings("unchecked")
    public static <E> List<E> newSynchronizedArrayList(Collection<E> initial) {
        if (initial instanceof SynchronizedSnapshotArrayList<?> existing) {
            return (List<E>) existing;
        }
        SynchronizedSnapshotArrayList<E> list = new SynchronizedSnapshotArrayList<>();
        if (initial != null && !initial.isEmpty()) {
            list.addAll(initial);
        }
        return list;
    }

    /** Idempotently upgrades a Set into a ConcurrentHashMap-backed key set preserving elements. */
    @SuppressWarnings("unchecked")
    public static <E> Set<E> newConcurrentSet(Collection<E> initial) {
        if (initial instanceof ConcurrentHashMap.KeySetView<?, ?> existing) {
            return (Set<E>) existing;
        }
        Set<E> set = ConcurrentHashMap.newKeySet();
        if (initial != null && !initial.isEmpty()) {
            for (E item : initial) {
                if (item != null) {
                    set.add(item);
                }
            }
        }
        return set;
    }

    /** Synchronized LinkedList subclass preserving exact LinkedList bytecode descriptors while
     * serving defensive snapshot iterators so concurrent readers never observe CME or link tearing. */
    public static final class SynchronizedSnapshotLinkedList<E> extends LinkedList<E> {

        @Override
        public synchronized E getFirst() {
            return super.getFirst();
        }

        @Override
        public synchronized E getLast() {
            return super.getLast();
        }

        @Override
        public synchronized E removeFirst() {
            return super.removeFirst();
        }

        @Override
        public synchronized E removeLast() {
            return super.removeLast();
        }

        @Override
        public synchronized void addFirst(E e) {
            super.addFirst(e);
        }

        @Override
        public synchronized void addLast(E e) {
            super.addLast(e);
        }

        @Override
        public synchronized boolean contains(Object o) {
            return super.contains(o);
        }

        @Override
        public synchronized boolean containsAll(Collection<?> c) {
            return super.containsAll(c);
        }

        @Override
        public synchronized int size() {
            return super.size();
        }

        @Override
        public synchronized boolean isEmpty() {
            return super.isEmpty();
        }

        @Override
        public synchronized boolean add(E e) {
            return super.add(e);
        }

        @Override
        public synchronized boolean remove(Object o) {
            return super.remove(o);
        }

        @Override
        public synchronized boolean addAll(Collection<? extends E> c) {
            return super.addAll(c);
        }

        @Override
        public synchronized boolean addAll(int index, Collection<? extends E> c) {
            return super.addAll(index, c);
        }

        @Override
        public synchronized boolean removeAll(Collection<?> c) {
            return super.removeAll(c);
        }

        @Override
        public synchronized boolean retainAll(Collection<?> c) {
            return super.retainAll(c);
        }

        @Override
        public synchronized boolean removeIf(Predicate<? super E> filter) {
            return super.removeIf(filter);
        }

        @Override
        public synchronized void clear() {
            super.clear();
        }

        @Override
        public synchronized E get(int index) {
            return super.get(index);
        }

        @Override
        public synchronized E set(int index, E element) {
            return super.set(index, element);
        }

        @Override
        public synchronized void add(int index, E element) {
            super.add(index, element);
        }

        @Override
        public synchronized E remove(int index) {
            return super.remove(index);
        }

        @Override
        public synchronized int indexOf(Object o) {
            return super.indexOf(o);
        }

        @Override
        public synchronized int lastIndexOf(Object o) {
            return super.lastIndexOf(o);
        }

        @Override
        public synchronized E peek() {
            return super.peek();
        }

        @Override
        public synchronized E element() {
            return super.element();
        }

        @Override
        public synchronized E poll() {
            return super.poll();
        }

        @Override
        public synchronized E remove() {
            return super.remove();
        }

        @Override
        public synchronized boolean offer(E e) {
            return super.offer(e);
        }

        @Override
        public synchronized boolean offerFirst(E e) {
            return super.offerFirst(e);
        }

        @Override
        public synchronized boolean offerLast(E e) {
            return super.offerLast(e);
        }

        @Override
        public synchronized E peekFirst() {
            return super.peekFirst();
        }

        @Override
        public synchronized E peekLast() {
            return super.peekLast();
        }

        @Override
        public synchronized E pollFirst() {
            return super.pollFirst();
        }

        @Override
        public synchronized E pollLast() {
            return super.pollLast();
        }

        @Override
        public synchronized void push(E e) {
            super.push(e);
        }

        @Override
        public synchronized E pop() {
            return super.pop();
        }

        @Override
        public synchronized boolean removeFirstOccurrence(Object o) {
            return super.removeFirstOccurrence(o);
        }

        @Override
        public synchronized boolean removeLastOccurrence(Object o) {
            return super.removeLastOccurrence(o);
        }

        @Override
        public synchronized Object[] toArray() {
            return super.toArray();
        }

        @Override
        public synchronized <T> T[] toArray(T[] a) {
            return super.toArray(a);
        }

        @Override
        public synchronized Iterator<E> iterator() {
            return new ArrayList<>(this).iterator();
        }

        @Override
        public synchronized ListIterator<E> listIterator() {
            return new ArrayList<>(this).listIterator();
        }

        @Override
        public synchronized ListIterator<E> listIterator(int index) {
            return new ArrayList<>(this).listIterator(index);
        }

        @Override
        public synchronized Iterator<E> descendingIterator() {
            LinkedList<E> copy = new LinkedList<>(this);
            return copy.descendingIterator();
        }

        @Override
        public synchronized Spliterator<E> spliterator() {
            return new ArrayList<>(this).spliterator();
        }

        @Override
        public synchronized List<E> subList(int fromIndex, int toIndex) {
            return new ArrayList<>(super.subList(fromIndex, toIndex));
        }

        @Override
        public synchronized void forEach(Consumer<? super E> action) {
            super.forEach(action);
        }

        @Override
        public synchronized void sort(Comparator<? super E> c) {
            super.sort(c);
        }

        @Override
        public synchronized void replaceAll(UnaryOperator<E> operator) {
            super.replaceAll(operator);
        }

        @Override
        public synchronized Object clone() {
            SynchronizedSnapshotLinkedList<E> copy = new SynchronizedSnapshotLinkedList<>();
            copy.addAll(this);
            return copy;
        }

        @Override
        public synchronized boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public synchronized int hashCode() {
            return super.hashCode();
        }

        @Override
        public synchronized String toString() {
            return super.toString();
        }
    }

    /** Synchronized ArrayList subclass serving defensive snapshot iterators for concurrent list queues. */
    public static final class SynchronizedSnapshotArrayList<E> extends ArrayList<E> {

        @Override
        public synchronized int size() {
            return super.size();
        }

        @Override
        public synchronized boolean isEmpty() {
            return super.isEmpty();
        }

        @Override
        public synchronized boolean contains(Object o) {
            return super.contains(o);
        }

        @Override
        public synchronized boolean containsAll(Collection<?> c) {
            return super.containsAll(c);
        }

        @Override
        public synchronized int indexOf(Object o) {
            return super.indexOf(o);
        }

        @Override
        public synchronized int lastIndexOf(Object o) {
            return super.lastIndexOf(o);
        }

        @Override
        public synchronized Object[] toArray() {
            return super.toArray();
        }

        @Override
        public synchronized <T> T[] toArray(T[] a) {
            return super.toArray(a);
        }

        @Override
        public synchronized E get(int index) {
            return super.get(index);
        }

        @Override
        public synchronized E set(int index, E element) {
            return super.set(index, element);
        }

        @Override
        public synchronized boolean add(E e) {
            return super.add(e);
        }

        @Override
        public synchronized void add(int index, E element) {
            super.add(index, element);
        }

        @Override
        public synchronized E remove(int index) {
            return super.remove(index);
        }

        @Override
        public synchronized boolean remove(Object o) {
            return super.remove(o);
        }

        @Override
        public synchronized void clear() {
            super.clear();
        }

        @Override
        public synchronized boolean addAll(Collection<? extends E> c) {
            return super.addAll(c);
        }

        @Override
        public synchronized boolean addAll(int index, Collection<? extends E> c) {
            return super.addAll(index, c);
        }

        @Override
        public synchronized boolean removeAll(Collection<?> c) {
            return super.removeAll(c);
        }

        @Override
        public synchronized boolean retainAll(Collection<?> c) {
            return super.retainAll(c);
        }

        @Override
        public synchronized boolean removeIf(Predicate<? super E> filter) {
            return super.removeIf(filter);
        }

        @Override
        public synchronized Iterator<E> iterator() {
            return new ArrayList<>(this).iterator();
        }

        @Override
        public synchronized ListIterator<E> listIterator() {
            return new ArrayList<>(this).listIterator();
        }

        @Override
        public synchronized ListIterator<E> listIterator(int index) {
            return new ArrayList<>(this).listIterator(index);
        }

        @Override
        public synchronized Spliterator<E> spliterator() {
            return new ArrayList<>(this).spliterator();
        }

        @Override
        public synchronized List<E> subList(int fromIndex, int toIndex) {
            return new ArrayList<>(super.subList(fromIndex, toIndex));
        }

        @Override
        public synchronized void forEach(Consumer<? super E> action) {
            super.forEach(action);
        }

        @Override
        public synchronized void sort(Comparator<? super E> c) {
            super.sort(c);
        }

        @Override
        public synchronized void replaceAll(UnaryOperator<E> operator) {
            super.replaceAll(operator);
        }

        @Override
        public synchronized Object clone() {
            SynchronizedSnapshotArrayList<E> copy = new SynchronizedSnapshotArrayList<>();
            copy.addAll(this);
            return copy;
        }

        @Override
        public synchronized boolean equals(Object o) {
            return super.equals(o);
        }

        @Override
        public synchronized int hashCode() {
            return super.hashCode();
        }

        @Override
        public synchronized String toString() {
            return super.toString();
        }
    }

    /** Bridge exposing a monotonic instance lock id for deterministic dual-lock ordering. */
    public interface OrderedLockIdBridge {

        /** Returns the monotonic lock ordering identifier for this instance. */
        long prts$orderedLockId();
    }

    private static final AtomicLong SUMMARY_LOCK_SEQ = new AtomicLong(1L);

    /** Allocates a strictly monotonic lock identifier for deadlock-free ordered dual locking. */
    public static long nextSummaryLockId() {
        return SUMMARY_LOCK_SEQ.getAndIncrement();
    }

    /** Tracks an in-flight cache computation for bounded per-key single-flight coalescing. */
    public static final class CacheInFlightSlot {

        public final Thread owner;
        public final CompletableFuture<Object> future = new CompletableFuture<>();

        public CacheInFlightSlot(Thread owner) {
            this.owner = owner;
        }
    }

    /** Executes single-flight per-key cache loading for periodic caches when no outer lock is held. */
    public static Object getOrCoalesceCache(
        Object key,
        Callable<?> loader,
        int ticksUntilTimeout,
        Function<Object, Object> getIfPresent,
        BiConsumer<Object, Object> publish,
        ConcurrentHashMap<Object, CacheInFlightSlot> inFlight,
        AtomicLong invalidateGen,
        Predicate<Throwable> isControlledSignal,
        Callable<Object> fallback,
        long followerTimeoutMs) throws ExecutionException {
        if (key == null || loader == null) {
            return invokeFallback(fallback);
        }
        Object hit = getIfPresent.apply(key);
        if (hit != null) {
            return hit;
        }
        if (ticksUntilTimeout <= 1 || LockCallbackDeferral.hasOuterLock()) {
            return invokeFallback(fallback);
        }
        CacheInFlightSlot mine = new CacheInFlightSlot(Thread.currentThread());
        CacheInFlightSlot existing = inFlight.putIfAbsent(key, mine);
        if (existing == null) {
            long startGen = invalidateGen.get();
            try {
                Object val = loader.call();
                if (val != null && invalidateGen.get() == startGen) {
                    publish.accept(key, val);
                }
                mine.future.complete(val);
                return val;
            } catch (Throwable t) {
                mine.future.completeExceptionally(t);
                if (t instanceof Error err) {
                    throw err;
                }
                if (PrtsWorldWriteTaps.isControlledSignal(t)
                    || (isControlledSignal != null && isControlledSignal.test(t))) {
                    if (t instanceof RuntimeException re) {
                        throw re;
                    }
                    throw new RuntimeException(t);
                }
                if (t instanceof ExecutionException ee) {
                    throw ee;
                }
                throw new ExecutionException(t);
            } finally {
                inFlight.remove(key, mine);
            }
        }
        if (existing.owner == Thread.currentThread()) {
            return invokeFallback(fallback);
        }
        try {
            Object coalesced = existing.future.get(followerTimeoutMs, TimeUnit.MILLISECONDS);
            return coalesced != null ? coalesced : invokeFallback(fallback);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            return invokeFallback(fallback);
        } catch (TimeoutException | ExecutionException ignored) {
            return invokeFallback(fallback);
        }
    }

    private static Object invokeFallback(Callable<Object> fallback) throws ExecutionException {
        try {
            return fallback.call();
        } catch (Error | RuntimeException | ExecutionException ex) {
            throw ex;
        } catch (Throwable t) {
            throw new ExecutionException(t);
        }
    }

    /** Slot extraction callback bridging NeoForge IItemHandler into common exact-extract logic. */
    @FunctionalInterface
    public interface SlotExtractor {

        ItemStack extract(int slot, int amount, boolean simulate);
    }

    private static final class ExactCandidate {
        final int orderIdx;
        final ItemStack template;
        final boolean unwinnable;
        int count;
        int slotCount;
        int[] slots;
        int[] counts;

        ExactCandidate(int orderIdx, ItemStack template, boolean unwinnable) {
            this.orderIdx = orderIdx;
            this.template = template;
            this.unwinnable = unwinnable;
        }

        void addSlot(int slot, int taken) {
            if (this.slots == null) {
                this.slots = new int[4];
                this.counts = new int[4];
            } else if (this.slotCount == this.slots.length) {
                int nextLen = this.slots.length << 1;
                int[] ns = new int[nextLen];
                int[] nc = new int[nextLen];
                System.arraycopy(this.slots, 0, ns, 0, this.slotCount);
                System.arraycopy(this.counts, 0, nc, 0, this.slotCount);
                this.slots = ns;
                this.counts = nc;
            }
            this.slots[this.slotCount] = slot;
            this.counts[this.slotCount] = taken;
            this.slotCount++;
            this.count += taken;
        }
    }

    /** Single-pass O(S) exact-count extraction preserving vanilla first-appearance selection order,
     * maxStackSize bounds, single-slot zero-allocation fast path, and shared-pool tail fallback. */
    public static ItemStack extractExactly(
        Object inv,
        int slots,
        IntFunction<ItemStack> getStackInSlot,
        SlotExtractor extractItem,
        Predicate<ItemStack> test,
        int amount,
        boolean simulate) {
        if (amount <= 0 || slots <= 0 || test == null) {
            return ItemStack.EMPTY;
        }
        PrtsInventoryEpoch.NonEmptyBitmapHandler bmp =
            (inv instanceof PrtsInventoryEpoch.NonEmptyBitmapHandler b && b.prts$bitmapReady()) ? b : null;
        if (bmp != null && bmp.prts$nonEmptyCount() == 0) {
            return ItemStack.EMPTY;
        }
        ArrayList<ExactCandidate> ordered = null;
        IdentityHashMap<Item, ArrayList<ExactCandidate>> byItem = null;
        int bestOrderIdx = Integer.MAX_VALUE;

        int slot = bmp != null ? bmp.prts$nextNonEmptySlot(0) : 0;
        while (slot >= 0 && slot < slots) {
            ItemStack inSlot = getStackInSlot.apply(slot);
            if (inSlot != null && !inSlot.isEmpty()) {
                ExactCandidate matched = byItem != null ? findExactCandidate(byItem, inSlot) : null;
                if (matched != null) {
                    if (!matched.unwinnable && matched.orderIdx < bestOrderIdx && matched.count < amount) {
                        int req = Math.min(amount - matched.count, inSlot.getMaxStackSize());
                        if (req > 0) {
                            ItemStack sim = extractItem.extract(slot, req, true);
                            if (sim != null && !sim.isEmpty()
                                && ItemStack.isSameItemSameComponents(sim, matched.template)
                                && matched.count + sim.getCount() <= matched.template.getMaxStackSize()
                                && test.test(sim)) {
                                matched.addSlot(slot, sim.getCount());
                                if (matched.count >= amount) {
                                    bestOrderIdx = Math.min(bestOrderIdx, matched.orderIdx);
                                    if (bestOrderIdx == 0) {
                                        break;
                                    }
                                }
                            }
                        }
                    }
                } else if (bestOrderIdx == Integer.MAX_VALUE) {
                    int req = Math.min(amount, inSlot.getMaxStackSize());
                    if (req > 0) {
                        ItemStack sim = extractItem.extract(slot, req, true);
                        if (sim != null && !sim.isEmpty()) {
                            if (sim.getMaxStackSize() < amount) {
                                if (ItemStack.isSameItemSameComponents(inSlot, sim)) {
                                    if (byItem == null) {
                                        byItem = new IdentityHashMap<>(8);
                                    }
                                    registerExactCandidate(byItem, new ExactCandidate(-1, sim.copy(), true));
                                }
                            } else if (test.test(sim)) {
                                if ((ordered == null || ordered.isEmpty()) && sim.getCount() >= amount) {
                                    if (simulate) {
                                        return sim.copyWithCount(amount);
                                    }
                                    ItemStack got = extractItem.extract(slot, amount, false);
                                    if (got != null && got.getCount() >= amount) {
                                        return got;
                                    }
                                    return finishSharedPoolTailExtract(
                                        bmp, slots, slot + 1, getStackInSlot, extractItem, test,
                                        sim.copy(), got == null ? ItemStack.EMPTY : got.copy(), amount);
                                }
                                ExactCandidate existingBySim = byItem != null ? findExactCandidate(byItem, sim) : null;
                                if (existingBySim != null) {
                                    if (!existingBySim.unwinnable
                                        && existingBySim.orderIdx < bestOrderIdx
                                        && existingBySim.count + sim.getCount()
                                            <= existingBySim.template.getMaxStackSize()) {
                                        existingBySim.addSlot(slot, sim.getCount());
                                        if (existingBySim.count >= amount) {
                                            bestOrderIdx = Math.min(bestOrderIdx, existingBySim.orderIdx);
                                            if (bestOrderIdx == 0) {
                                                break;
                                            }
                                        }
                                    }
                                } else {
                                    if (ordered == null) {
                                        ordered = new ArrayList<>(8);
                                    }
                                    if (byItem == null) {
                                        byItem = new IdentityHashMap<>(8);
                                    }
                                    ExactCandidate created = new ExactCandidate(ordered.size(), sim.copy(), false);
                                    created.addSlot(slot, sim.getCount());
                                    ordered.add(created);
                                    registerExactCandidate(byItem, created);
                                    if (created.count >= amount) {
                                        bestOrderIdx = Math.min(bestOrderIdx, created.orderIdx);
                                        if (bestOrderIdx == 0) {
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            slot = bmp != null ? bmp.prts$nextNonEmptySlot(slot + 1) : slot + 1;
        }

        if (ordered == null || bestOrderIdx == Integer.MAX_VALUE) {
            return ItemStack.EMPTY;
        }
        ExactCandidate winner = ordered.get(bestOrderIdx);
        if (simulate) {
            return winner.template.copyWithCount(amount);
        }
        ItemStack extracted = ItemStack.EMPTY;
        int remaining = amount;
        int lastSlot = -1;
        int maxStack = winner.template.getMaxStackSize();
        for (int i = 0; i < winner.slotCount && remaining > 0; i++) {
            int s = winner.slots[i];
            int take = Math.min(remaining, Math.min(winner.counts[i], maxStack - extracted.getCount()));
            if (take <= 0) {
                break;
            }
            ItemStack got = extractItem.extract(s, take, false);
            lastSlot = s;
            if (got != null && !got.isEmpty()) {
                if (extracted.isEmpty()) {
                    extracted = got.copy();
                } else {
                    extracted.grow(got.getCount());
                }
                remaining = amount - extracted.getCount();
            }
        }
        if (remaining > 0) {
            return finishSharedPoolTailExtract(
                bmp, slots, lastSlot + 1, getStackInSlot, extractItem, test, winner.template, extracted, amount);
        }
        return extracted.getCount() < amount ? ItemStack.EMPTY : extracted;
    }

    private static ItemStack finishSharedPoolTailExtract(
        PrtsInventoryEpoch.NonEmptyBitmapHandler bmp,
        int slots,
        int startSlot,
        IntFunction<ItemStack> getStackInSlot,
        SlotExtractor extractItem,
        Predicate<ItemStack> test,
        ItemStack template,
        ItemStack extracted,
        int amount) {
        int remaining = amount - extracted.getCount();
        int maxStack = template.getMaxStackSize();
        int slot = bmp != null ? bmp.prts$nextNonEmptySlot(startSlot) : startSlot;
        while (slot >= 0 && slot < slots && remaining > 0) {
            ItemStack inSlot = getStackInSlot.apply(slot);
            if (inSlot != null && !inSlot.isEmpty()) {
                int req = Math.min(remaining, inSlot.getMaxStackSize());
                if (req > 0) {
                    ItemStack sim = extractItem.extract(slot, req, true);
                    if (sim != null && !sim.isEmpty()
                        && ItemStack.isSameItemSameComponents(sim, template)
                        && extracted.getCount() + sim.getCount() <= maxStack
                        && test.test(sim)) {
                        ItemStack got = extractItem.extract(slot, sim.getCount(), false);
                        if (got != null && !got.isEmpty()) {
                            if (extracted.isEmpty()) {
                                extracted = got.copy();
                            } else {
                                extracted.grow(got.getCount());
                            }
                            remaining = amount - extracted.getCount();
                        }
                    }
                }
            }
            slot = bmp != null ? bmp.prts$nextNonEmptySlot(slot + 1) : slot + 1;
        }
        return extracted.getCount() < amount ? ItemStack.EMPTY : extracted;
    }

    private static ExactCandidate findExactCandidate(
        IdentityHashMap<Item, ArrayList<ExactCandidate>> byItem, ItemStack stack) {
        ArrayList<ExactCandidate> bucket = byItem.get(stack.getItem());
        if (bucket == null) {
            return null;
        }
        for (int i = 0, n = bucket.size(); i < n; i++) {
            ExactCandidate c = bucket.get(i);
            if (ItemStack.isSameItemSameComponents(stack, c.template)) {
                return c;
            }
        }
        return null;
    }

    private static void registerExactCandidate(
        IdentityHashMap<Item, ArrayList<ExactCandidate>> byItem, ExactCandidate candidate) {
        ArrayList<ExactCandidate> bucket = byItem.get(candidate.template.getItem());
        if (bucket == null) {
            bucket = new ArrayList<>(2);
            byItem.put(candidate.template.getItem(), bucket);
        }
        bucket.add(candidate);
    }

    /** Server-side swept AABB bounds and passenger anti-kick helper for Create contraption collision. */
    public static final class ContraptionSweptHelper {

        private static final ClassValue<ContraptionHandles> HANDLES = new ClassValue<>() {
            @Override
            protected ContraptionHandles computeValue(Class<?> type) {
                return resolveHandles(type);
            }
        };

        private static final ClassValue<Boolean> STATIC_OR_PREEXPANDED_CONTRAPTION = new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                    String n = cur.getName();
                    if ("com.simibubi.create.content.contraptions.TranslatingContraption".equals(n)
                        || "com.simibubi.create.content.contraptions.bearing.BearingContraption".equals(n)
                        || "com.simibubi.create.content.contraptions.bearing.ClockworkContraption".equals(n)) {
                        return Boolean.TRUE;
                    }
                }
                return Boolean.FALSE;
            }
        };

        private static final ClassValue<Boolean> CONTROLLED_ENTITY_CLASS = new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                    if ("com.simibubi.create.content.contraptions.ControlledContraptionEntity".equals(cur.getName())) {
                        return Boolean.TRUE;
                    }
                }
                return Boolean.FALSE;
            }
        };

        private static final ClassValue<ContraptionSafetyHandles> SAFETY_HANDLES = new ClassValue<>() {
            @Override
            protected ContraptionSafetyHandles computeValue(Class<?> type) {
                return resolveSafetyHandles(type);
            }
        };

        private static final ClassValue<ControlledEntitySafetyHandles> CONTROLLED_ENTITY_HANDLES = new ClassValue<>() {
            @Override
            protected ControlledEntitySafetyHandles computeValue(Class<?> type) {
                return resolveControlledEntityHandles(type);
            }
        };

        private static final ClassValue<StorageSyncHandles> STORAGE_SYNC_HANDLES = new ClassValue<>() {
            @Override
            protected StorageSyncHandles computeValue(Class<?> type) {
                return new StorageSyncHandles(
                    findFieldGetter(type, "syncedItems"),
                    findFieldGetter(type, "syncedFluids"));
            }
        };

        private static final ClassValue<Boolean> IS_CONTROL_CONTRAPTION = new ClassValue<>() {
            @Override
            protected Boolean computeValue(Class<?> type) {
                return implementsInterfaceNamed(
                    type, "com.simibubi.create.content.contraptions.IControlContraption");
            }
        };

        private static final ClassValue<java.lang.invoke.MethodHandle> CONTROLLER_IS_ATTACHED = new ClassValue<>() {
            @Override
            protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
                return findAttachedMethodHandle(type);
            }
        };

        private static boolean implementsInterfaceNamed(Class<?> type, String target) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                for (Class<?> iface : cur.getInterfaces()) {
                    if (target.equals(iface.getName()) || implementsInterfaceNamed(iface, target)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static java.lang.invoke.MethodHandle findAttachedMethodHandle(Class<?> type) {
            for (java.lang.reflect.Method m : type.getMethods()) {
                if ("isAttachedTo".equals(m.getName()) && m.getParameterCount() == 1
                        && m.getReturnType() == boolean.class) {
                    try {
                        m.setAccessible(true);
                        return java.lang.invoke.MethodHandles.lookup().unreflect(m);
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
            }
            return findMethodHandle(type, "isAttachedTo", 1);
        }

        private static final class ControlledEntitySafetyHandles {
            final java.lang.invoke.MethodHandle controllerPos;
            final java.lang.invoke.MethodHandle initialized;
            final java.lang.invoke.MethodHandle getController;

            ControlledEntitySafetyHandles(java.lang.invoke.MethodHandle controllerPos,
                                          java.lang.invoke.MethodHandle initialized,
                                          java.lang.invoke.MethodHandle getController) {
                this.controllerPos = controllerPos;
                this.initialized = initialized;
                this.getController = getController;
            }
        }

        private static final class ContraptionSafetyHandles {
            final java.lang.invoke.MethodHandle actors;
            final java.lang.invoke.MethodHandle interactors;
            final java.lang.invoke.MethodHandle disassembled;
            final java.lang.invoke.MethodHandle storage;

            ContraptionSafetyHandles(java.lang.invoke.MethodHandle actors,
                                     java.lang.invoke.MethodHandle interactors,
                                     java.lang.invoke.MethodHandle disassembled,
                                     java.lang.invoke.MethodHandle storage) {
                this.actors = actors;
                this.interactors = interactors;
                this.disassembled = disassembled;
                this.storage = storage;
            }
        }

        private static final class StorageSyncHandles {
            final java.lang.invoke.MethodHandle syncedItems;
            final java.lang.invoke.MethodHandle syncedFluids;

            StorageSyncHandles(java.lang.invoke.MethodHandle syncedItems,
                               java.lang.invoke.MethodHandle syncedFluids) {
                this.syncedItems = syncedItems;
                this.syncedFluids = syncedFluids;
            }
        }

        private static java.lang.invoke.MethodHandle findFieldGetter(Class<?> type, String fieldName) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                try {
                    java.lang.reflect.Field f = cur.getDeclaredField(fieldName);
                    f.setAccessible(true);
                    return java.lang.invoke.MethodHandles.lookup().unreflectGetter(f);
                } catch (NoSuchFieldException ignored) {
                } catch (Throwable ignored) {
                    return null;
                }
            }
            return null;
        }

        private static java.lang.invoke.MethodHandle findMethodHandle(Class<?> type, String methodName, int arity) {
            for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                for (java.lang.reflect.Method m : cur.getDeclaredMethods()) {
                    if (m.getName().equals(methodName) && m.getParameterCount() == arity) {
                        try {
                            m.setAccessible(true);
                            return java.lang.invoke.MethodHandles.lookup().unreflect(m);
                        } catch (Throwable ignored) {
                            return null;
                        }
                    }
                }
            }
            return null;
        }

        private static ControlledEntitySafetyHandles resolveControlledEntityHandles(Class<?> entityType) {
            return new ControlledEntitySafetyHandles(
                findFieldGetter(entityType, "controllerPos"),
                findFieldGetter(entityType, "initialized"),
                findMethodHandle(entityType, "getController", 0));
        }

        private static ContraptionSafetyHandles resolveSafetyHandles(Class<?> contraptionType) {
            return new ContraptionSafetyHandles(
                findFieldGetter(contraptionType, "actors"),
                findFieldGetter(contraptionType, "interactors"),
                findFieldGetter(contraptionType, "disassembled"),
                findFieldGetter(contraptionType, "storage"));
        }

        /** Returns true when {@code entity} is an initialized, controller-attached controlled Create
         * contraption with no actors, no moving interactors, no synced mounted storage, no
         * passengers, and zero linear velocity so its tick can safely run on a worker island. */
        public static boolean isWorkerSafeStationaryContraption(Entity entity) {
            if (entity == null || entity.isRemoved() || !entity.isAlive()
                    || entity.isVehicle() || entity.isPassenger()
                    || !CONTROLLED_ENTITY_CLASS.get(entity.getClass())) {
                return false;
            }
            Vec3 vel = entity.getDeltaMovement();
            if (vel != null && vel.lengthSqr() > 0.0D) {
                return false;
            }
            ContraptionHandles handles = HANDLES.get(entity.getClass());
            ControlledEntitySafetyHandles entityHandles = CONTROLLED_ENTITY_HANDLES.get(entity.getClass());
            if (handles.getContraption == null || entityHandles.controllerPos == null
                    || entityHandles.initialized == null) {
                return false;
            }
            try {
                if (!(boolean) entityHandles.initialized.invoke(entity)) {
                    return false;
                }
                Object ctrlPosObj = entityHandles.controllerPos.invoke(entity);
                if (!(ctrlPosObj instanceof net.minecraft.core.BlockPos ctrlPos)) {
                    return false;
                }
                net.minecraft.world.level.Level lvl = entity.level();
                if (lvl == null) {
                    return false;
                }
                Object controller;
                if (lvl instanceof net.minecraft.server.level.ServerLevel serverLevel) {
                    if (serverLevel.isOutsideBuildHeight(ctrlPos)) {
                        return false;
                    }
                    net.minecraft.world.level.chunk.LevelChunk chunk = serverLevel.getChunkSource()
                        .getChunkNow(ctrlPos.getX() >> 4, ctrlPos.getZ() >> 4);
                    if (chunk == null) {
                        return false;
                    }
                    controller = chunk.getBlockEntities().get(ctrlPos);
                } else {
                    if (!lvl.isLoaded(ctrlPos) || entityHandles.getController == null) {
                        return false;
                    }
                    controller = entityHandles.getController.invoke(entity);
                }
                if (controller == null || !IS_CONTROL_CONTRAPTION.get(controller.getClass())) {
                    return false;
                }
                java.lang.invoke.MethodHandle attachedHandle = CONTROLLER_IS_ATTACHED.get(controller.getClass());
                if (attachedHandle == null || !(boolean) attachedHandle.invoke(controller, entity)) {
                    return false;
                }
                Object contraption = handles.getContraption.invoke(entity);
                if (contraption == null) {
                    return false;
                }
                ContraptionSafetyHandles safety = SAFETY_HANDLES.get(contraption.getClass());
                if (safety.actors == null || safety.interactors == null
                        || safety.disassembled == null || safety.storage == null) {
                    return false;
                }
                if ((boolean) safety.disassembled.invoke(contraption)) {
                    return false;
                }
                Object actors = safety.actors.invoke(contraption);
                if (!(actors instanceof java.util.Collection<?> c) || !c.isEmpty()) {
                    return false;
                }
                Object interactors = safety.interactors.invoke(contraption);
                if (!(interactors instanceof java.util.Map<?, ?> interactorsMap) || !interactorsMap.isEmpty()) {
                    return false;
                }
                Object storage = safety.storage.invoke(contraption);
                if (storage != null) {
                    StorageSyncHandles sh = STORAGE_SYNC_HANDLES.get(storage.getClass());
                    if (sh.syncedItems == null || sh.syncedFluids == null) {
                        return false;
                    }
                    Object si = sh.syncedItems.invoke(storage);
                    if (!(si instanceof java.util.Map<?, ?> itemsMap) || !itemsMap.isEmpty()) {
                        return false;
                    }
                    Object sf = sh.syncedFluids.invoke(storage);
                    if (!(sf instanceof java.util.Map<?, ?> fluidsMap) || !fluidsMap.isEmpty()) {
                        return false;
                    }
                }
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        private static final ClassValue<java.lang.invoke.MethodHandle> CONTRAPTION_BOUNDS_FIELD = new ClassValue<>() {
            @Override
            protected java.lang.invoke.MethodHandle computeValue(Class<?> type) {
                for (Class<?> cur = type; cur != null && cur != Object.class; cur = cur.getSuperclass()) {
                    try {
                        java.lang.reflect.Field f = cur.getDeclaredField("bounds");
                        f.setAccessible(true);
                        return java.lang.invoke.MethodHandles.lookup().unreflectGetter(f);
                    } catch (NoSuchFieldException ignored) {
                    } catch (Throwable ignored) {
                        return null;
                    }
                }
                return null;
            }
        };

        private static final class ContraptionHandles {
            final java.lang.invoke.MethodHandle getPrevPositionVec;
            final java.lang.invoke.MethodHandle getContraption;
            final java.lang.invoke.MethodHandle toGlobalVector3;

            ContraptionHandles(java.lang.invoke.MethodHandle prevPos,
                               java.lang.invoke.MethodHandle contraption,
                               java.lang.invoke.MethodHandle toGlobal3) {
                this.getPrevPositionVec = prevPos;
                this.getContraption = contraption;
                this.toGlobalVector3 = toGlobal3;
            }
        }

        private ContraptionSweptHelper() {
        }

        private static ContraptionHandles resolveHandles(Class<?> type) {
            java.lang.invoke.MethodHandles.Lookup lookup = java.lang.invoke.MethodHandles.publicLookup();
            java.lang.invoke.MethodHandle prevPos = null;
            java.lang.invoke.MethodHandle contraption = null;
            java.lang.invoke.MethodHandle toGlobal3 = null;
            try {
                prevPos = lookup.unreflect(type.getMethod("getPrevPositionVec"));
            } catch (Throwable ignored) {
            }
            try {
                contraption = lookup.unreflect(type.getMethod("getContraption"));
            } catch (Throwable ignored) {
            }
            try {
                toGlobal3 = lookup.unreflect(type.getMethod("toGlobalVector", Vec3.class, float.class, boolean.class));
            } catch (Throwable ignored) {
            }
            return new ContraptionHandles(prevPos, contraption, toGlobal3);
        }

        /** Computes a conservative world-space swept AABB covering both previous and current poses,
         * or returns null (fail-open) if handles are unavailable. */
        public static AABB computeSweptWorldBounds(Entity contraptionEntity) {
            if (contraptionEntity == null) {
                return null;
            }
            AABB entityBounds = contraptionEntity.getBoundingBox();
            if (entityBounds == null) {
                return null;
            }
            ContraptionHandles handles = HANDLES.get(contraptionEntity.getClass());
            if (handles.getPrevPositionVec == null || handles.getContraption == null) {
                return null;
            }
            try {
                Vec3 prevPos = (Vec3) handles.getPrevPositionVec.invoke(contraptionEntity);
                Object contraption = handles.getContraption.invoke(contraptionEntity);
                if (prevPos == null || contraption == null) {
                    return null;
                }
                Vec3 motion = contraptionEntity.position().subtract(prevPos);
                AABB baseSwept = entityBounds.expandTowards(-motion.x, -motion.y, -motion.z);
                if (CONTROLLED_ENTITY_CLASS.get(contraptionEntity.getClass())
                    || STATIC_OR_PREEXPANDED_CONTRAPTION.get(contraption.getClass())) {
                    return baseSwept.inflate(2.0D);
                }
                if (handles.toGlobalVector3 == null) {
                    return null;
                }
                java.lang.invoke.MethodHandle boundsGetter = CONTRAPTION_BOUNDS_FIELD.get(contraption.getClass());
                if (boundsGetter == null) {
                    return null;
                }
                AABB localBounds = (AABB) boundsGetter.invoke(contraption);
                if (localBounds == null) {
                    return null;
                }
                return unionTransformedCorners(baseSwept, localBounds, (pt, partial, prev) -> {
                    try {
                        return (Vec3) handles.toGlobalVector3.invoke(contraptionEntity, pt, partial, prev);
                    } catch (Throwable t) {
                        return null;
                    }
                }, 2.5D);
            } catch (Throwable ignored) {
                return null;
            }
        }

        /** Functional transform bridging local contraption corner to world space for both poses. */
        @FunctionalInterface
        public interface LocalToWorldTransform {
            Vec3 toWorld(Vec3 localPoint, float partialTicks, boolean prev);
        }

        /** Transforms all 8 local AABB corners at current and previous poses and unions them with baseSwept. */
        public static AABB unionTransformedCorners(
            AABB baseSwept, AABB localBounds, LocalToWorldTransform transform, double inflateMargin) {
            double minX = baseSwept.minX;
            double minY = baseSwept.minY;
            double minZ = baseSwept.minZ;
            double maxX = baseSwept.maxX;
            double maxY = baseSwept.maxY;
            double maxZ = baseSwept.maxZ;
            double[] xs = {localBounds.minX, localBounds.maxX};
            double[] ys = {localBounds.minY, localBounds.maxY};
            double[] zs = {localBounds.minZ, localBounds.maxZ};
            for (int ix = 0; ix < 2; ix++) {
                for (int iy = 0; iy < 2; iy++) {
                    for (int iz = 0; iz < 2; iz++) {
                        Vec3 corner = new Vec3(xs[ix], ys[iy], zs[iz]);
                        Vec3 cur = transform.toWorld(corner, 1.0F, false);
                        Vec3 prev = transform.toWorld(corner, 0.0F, true);
                        if (cur == null || prev == null) {
                            return null;
                        }
                        if (cur.x < minX) minX = cur.x;
                        if (cur.y < minY) minY = cur.y;
                        if (cur.z < minZ) minZ = cur.z;
                        if (cur.x > maxX) maxX = cur.x;
                        if (cur.y > maxY) maxY = cur.y;
                        if (cur.z > maxZ) maxZ = cur.z;
                        if (prev.x < minX) minX = prev.x;
                        if (prev.y < minY) minY = prev.y;
                        if (prev.z < minZ) minZ = prev.z;
                        if (prev.x > maxX) maxX = prev.x;
                        if (prev.y > maxY) maxY = prev.y;
                        if (prev.z > maxZ) maxZ = prev.z;
                    }
                }
            }
            return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(inflateMargin);
        }

        private static final java.lang.invoke.MethodHandle ABOVE_GROUND_TICK_SETTER = resolveAboveGroundSetter();

        private static java.lang.invoke.MethodHandle resolveAboveGroundSetter() {
            try {
                java.lang.reflect.Field f = net.minecraft.server.network.ServerGamePacketListenerImpl.class
                    .getDeclaredField("aboveGroundTickCount");
                f.setAccessible(true);
                return java.lang.invoke.MethodHandles.lookup().unreflectSetter(f);
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static void resetAboveGroundTickCount(ServerPlayer player) {
            if (player.connection == null) {
                return;
            }
            java.lang.invoke.MethodHandle setter = ABOVE_GROUND_TICK_SETTER;
            if (setter != null) {
                try {
                    setter.invoke(player.connection, 0);
                } catch (Throwable ignored) {
                }
            }
        }

        /** Zero-stream recursive passenger scan clearing ServerPlayer anti-fly timers in place. */
        public static void clearServerPlayerAboveGroundTicks(Entity entity) {
            if (entity instanceof ServerPlayer sp) {
                resetAboveGroundTickCount(sp);
            }
            if (!entity.isVehicle()) {
                return;
            }
            List<Entity> passengers = entity.getPassengers();
            for (int i = 0, n = passengers.size(); i < n; i++) {
                clearServerPlayerAboveGroundTicks(passengers.get(i));
            }
        }

        /** Server-side single-pass filter combining original predicate, anti-fly clearing, and swept AABB cull. */
        public static boolean filterServerCandidate(
            Entity candidate, AABB contraptionSweptBounds, Predicate<Entity> originalPredicate) {
            if (candidate == null || !candidate.isAlive() || !originalPredicate.test(candidate)) {
                return false;
            }
            if (candidate instanceof ServerPlayer sp) {
                resetAboveGroundTickCount(sp);
                return false;
            }
            if (candidate.isVehicle()) {
                clearServerPlayerAboveGroundTicks(candidate);
            }
            if (contraptionSweptBounds == null) {
                return true;
            }
            AABB entityBox = candidate.getBoundingBox();
            if (entityBox == null) {
                return true;
            }
            Vec3 dm = candidate.getDeltaMovement();
            AABB entitySwept = entityBox.expandTowards(dm.x, dm.y, dm.z).inflate(0.5D);
            return contraptionSweptBounds.intersects(entitySwept);
        }

        /** Functional range callback matching kernel WorkerPool parallel range execution. */
        @FunctionalInterface
        public interface RangeConsumer {
            void run(int from, int to);
        }

        /** Parallel range dispatcher injected by callers so support stays decoupled from kernel pools. */
        @FunctionalInterface
        public interface ParallelRangeExecutor {
            void execute(int count, int minChunk, RangeConsumer range);
        }

        private static final int MAX_OPEN_AIR_CHECK_BLOCKS = 125;
        private static final int PARALLEL_OBB_PAIR_THRESHOLD = 8;

        /** Returns true iff every block in the vanilla BlockCollisions footprint of {@code box} is loaded air. */
        public static boolean isOpenAirForBlockCollision(ServerLevel level, AABB box) {
            if (level == null || box == null) {
                return false;
            }
            int minX = Mth.floor(box.minX - 1.0E-7D) - 1;
            int maxX = Mth.floor(box.maxX + 1.0E-7D) + 1;
            int minY = Math.max(level.getMinBuildHeight(), Mth.floor(box.minY - 1.0E-7D) - 1);
            int maxY = Math.min(level.getMaxBuildHeight() - 1, Mth.floor(box.maxY + 1.0E-7D) + 1);
            int minZ = Mth.floor(box.minZ - 1.0E-7D) - 1;
            int maxZ = Mth.floor(box.maxZ + 1.0E-7D) + 1;
            if (minY > maxY) {
                return true;
            }
            long spanX = (long) maxX - minX + 1L;
            long spanY = (long) maxY - minY + 1L;
            long spanZ = (long) maxZ - minZ + 1L;
            if (spanX <= 0L || spanY <= 0L || spanZ <= 0L || spanX * spanY * spanZ > MAX_OPEN_AIR_CHECK_BLOCKS) {
                return false;
            }
            int minCx = minX >> 4;
            int maxCx = maxX >> 4;
            int minCz = minZ >> 4;
            int maxCz = maxZ >> 4;
            int minSy = minY >> 4;
            int maxSy = maxY >> 4;
            var chunkSource = level.getChunkSource();
            for (int cx = minCx; cx <= maxCx; cx++) {
                int bx0 = Math.max(minX, cx << 4) & 15;
                int bx1 = Math.min(maxX, (cx << 4) + 15) & 15;
                for (int cz = minCz; cz <= maxCz; cz++) {
                    LevelChunk chunk = chunkSource.getChunkNow(cx, cz);
                    if (chunk == null) {
                        return false;
                    }
                    LevelChunkSection[] sections = chunk.getSections();
                    int bz0 = Math.max(minZ, cz << 4) & 15;
                    int bz1 = Math.min(maxZ, (cz << 4) + 15) & 15;
                    for (int sy = minSy; sy <= maxSy; sy++) {
                        int secIdx = level.getSectionIndex(sy << 4);
                        if (secIdx < 0 || secIdx >= sections.length) {
                            continue;
                        }
                        LevelChunkSection section = sections[secIdx];
                        if (section == null || section.hasOnlyAir()) {
                            continue;
                        }
                        int by0 = Math.max(minY, sy << 4) & 15;
                        int by1 = Math.min(maxY, (sy << 4) + 15) & 15;
                        for (int ly = by0; ly <= by1; ly++) {
                            for (int lz = bz0; lz <= bz1; lz++) {
                                for (int lx = bx0; lx <= bx1; lx++) {
                                    if (!section.getBlockState(lx, ly, lz).isAir()) {
                                        return false;
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return true;
        }

        /** Returns true iff moving {@code entity} by {@code motion} stays strictly inside open air and world border
         * with no colliding entities, guaranteeing Entity.collideBoundingBox returns {@code motion} unchanged. */
        public static boolean isUnobstructedOpenAirMove(ServerLevel level, Entity entity, Vec3 motion) {
            if (level == null || entity == null || motion == null) {
                return false;
            }
            double lenSq = motion.lengthSqr();
            if (!Double.isFinite(lenSq) || lenSq > 16.0D) {
                return false;
            }
            AABB bb = entity.getBoundingBox();
            if (bb == null) {
                return false;
            }
            AABB swept = bb.expandTowards(motion.x, motion.y, motion.z);
            if (!level.getWorldBorder().isWithinBounds(swept)) {
                return false;
            }
            if (!isOpenAirForBlockCollision(level, swept)) {
                return false;
            }
            return level.getEntityCollisions(entity, swept).isEmpty();
        }

        /** Returns true iff {@code entity.setOnGround(true)} is a guaranteed no-op because the entity is
         * already grounded with no supporting world block and only air underneath its feet. */
        public static boolean canSkipRedundantSetOnGround(Entity entity) {
            if (entity == null || !entity.onGround() || entity.mainSupportingBlockPos.isPresent()
                    || !(entity.level() instanceof ServerLevel level)) {
                return false;
            }
            AABB bb = entity.getBoundingBox();
            if (bb == null) {
                return false;
            }
            AABB footBox = new AABB(bb.minX, bb.minY - 1.0E-6D, bb.minZ, bb.maxX, bb.minY, bb.maxZ);
            return isOpenAirForBlockCollision(level, footBox);
        }

        private static final int WORKER_APPLY_THRESHOLD = 32;
        private static final int WORK_SHARD_SIZE = 256;
        private static final ConcurrentMap<Object, Boolean> PURE_PHYSICS_CACHE =
            new MapMaker().weakKeys().makeMap();

        private static final class CreateRuntimeHandles {
            final MethodHandle worldAttachedGet;
            final Object loadedContraptionsAttached;
            final Object queuedAdditionsAttached;
            final MethodHandle isAliveOrStale;
            final MethodHandle getStaleTicks;
            final MethodHandle setStaleTicks;
            final MethodHandle getAnchorVec;
            final MethodHandle getRotationState;
            final MethodHandle canCollideWith;
            final MethodHandle getSimplifiedEntityColliders;
            final MethodHandle rotAsMatrix;
            final MethodHandle rotGetYawOffset;
            final MethodHandle rotHasVerticalRotation;
            final MethodHandle matrixTransform;
            final MethodHandle newOrientedBB;
            final MethodHandle obbSetRotation;
            final MethodHandle newCollisionList;
            final MethodHandle getWorldToLocalTranslation;
            final MethodHandle collideMany;
            final MethodHandle collideEntities;
            final MethodHandle respCollisionResponse;
            final MethodHandle respLocation;
            final MethodHandle respSurfaceCollision;
            final MethodHandle respTemporalResponse;
            final Class<?> contraptionEntityCls;
            final Class<?> carriageEntityCls;
            final MethodHandle getInteractors;
            final MethodHandle getBlocks;
            final MethodHandle getBounceMultiplier;
            final MethodHandle getCollidingEntities;

            CreateRuntimeHandles(
                    MethodHandle worldAttachedGet, Object loadedContraptionsAttached, Object queuedAdditionsAttached,
                    MethodHandle isAliveOrStale, MethodHandle getStaleTicks, MethodHandle setStaleTicks,
                    MethodHandle getAnchorVec, MethodHandle getRotationState, MethodHandle canCollideWith,
                    MethodHandle getSimplifiedEntityColliders, MethodHandle rotAsMatrix, MethodHandle rotGetYawOffset,
                    MethodHandle rotHasVerticalRotation, MethodHandle matrixTransform, MethodHandle newOrientedBB,
                    MethodHandle obbSetRotation, MethodHandle newCollisionList, MethodHandle getWorldToLocalTranslation,
                    MethodHandle collideMany, MethodHandle collideEntities, MethodHandle respCollisionResponse,
                    MethodHandle respLocation, MethodHandle respSurfaceCollision, MethodHandle respTemporalResponse,
                    Class<?> contraptionEntityCls, Class<?> carriageEntityCls, MethodHandle getInteractors,
                    MethodHandle getBlocks, MethodHandle getBounceMultiplier, MethodHandle getCollidingEntities) {
                this.worldAttachedGet = worldAttachedGet;
                this.loadedContraptionsAttached = loadedContraptionsAttached;
                this.queuedAdditionsAttached = queuedAdditionsAttached;
                this.isAliveOrStale = isAliveOrStale;
                this.getStaleTicks = getStaleTicks;
                this.setStaleTicks = setStaleTicks;
                this.getAnchorVec = getAnchorVec;
                this.getRotationState = getRotationState;
                this.canCollideWith = canCollideWith;
                this.getSimplifiedEntityColliders = getSimplifiedEntityColliders;
                this.rotAsMatrix = rotAsMatrix;
                this.rotGetYawOffset = rotGetYawOffset;
                this.rotHasVerticalRotation = rotHasVerticalRotation;
                this.matrixTransform = matrixTransform;
                this.newOrientedBB = newOrientedBB;
                this.obbSetRotation = obbSetRotation;
                this.newCollisionList = newCollisionList;
                this.getWorldToLocalTranslation = getWorldToLocalTranslation;
                this.collideMany = collideMany;
                this.collideEntities = collideEntities;
                this.respCollisionResponse = respCollisionResponse;
                this.respLocation = respLocation;
                this.respSurfaceCollision = respSurfaceCollision;
                this.respTemporalResponse = respTemporalResponse;
                this.contraptionEntityCls = contraptionEntityCls;
                this.carriageEntityCls = carriageEntityCls;
                this.getInteractors = getInteractors;
                this.getBlocks = getBlocks;
                this.getBounceMultiplier = getBounceMultiplier;
                this.getCollidingEntities = getCollidingEntities;
            }
        }

        private static volatile boolean createHandlesResolved;
        private static volatile CreateRuntimeHandles createHandles;

        private static CreateRuntimeHandles getCreateHandles(ClassLoader cl) {
            if (createHandlesResolved) {
                return createHandles;
            }
            synchronized (ContraptionSweptHelper.class) {
                if (createHandlesResolved) {
                    return createHandles;
                }
                createHandles = resolveCreateHandles(cl);
                createHandlesResolved = true;
                return createHandles;
            }
        }

        private static CreateRuntimeHandles resolveCreateHandles(ClassLoader cl) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Class<?> handlerCls = Class.forName("com.simibubi.create.content.contraptions.ContraptionHandler", false, cl);
                Class<?> colliderCls = Class.forName("com.simibubi.create.content.contraptions.ContraptionCollider", false, cl);
                Class<?> entityCls = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity", false, cl);
                Class<?> rotStateCls = Class.forName("com.simibubi.create.content.contraptions.AbstractContraptionEntity$ContraptionRotationState", false, cl);
                Class<?> contraptionCls = Class.forName("com.simibubi.create.content.contraptions.Contraption", false, cl);
                Class<?> matrixCls = Class.forName("com.simibubi.create.foundation.collision.Matrix3d", false, cl);
                Class<?> obbCls = Class.forName("com.simibubi.create.foundation.collision.OrientedBB", false, cl);
                Class<?> collListCls = Class.forName("com.simibubi.create.foundation.collision.CollisionList", false, cl);
                Class<?> contObbCls = Class.forName("com.simibubi.create.foundation.collision.ContinuousOBBCollider", false, cl);
                Class<?> respCls = Class.forName("com.simibubi.create.foundation.collision.ContinuousOBBCollider$CollisionResponse", false, cl);
                Class<?> worldAttachedCls = Class.forName("net.createmod.catnip.data.WorldAttached", false, cl);

                java.lang.reflect.Field loadedF = handlerCls.getDeclaredField("loadedContraptions");
                loadedF.setAccessible(true);
                Object loadedAttached = loadedF.get(null);
                java.lang.reflect.Field queuedF = handlerCls.getDeclaredField("queuedAdditions");
                queuedF.setAccessible(true);
                Object queuedAttached = queuedF.get(null);
                if (loadedAttached == null || queuedAttached == null) {
                    return null;
                }

                MethodHandle waGet = lookup.unreflect(worldAttachedCls.getMethod("get", net.minecraft.world.level.LevelAccessor.class));
                MethodHandle isAliveOrStale = lookup.unreflect(entityCls.getMethod("isAliveOrStale"));
                java.lang.reflect.Field staleF = entityCls.getDeclaredField("staleTicks");
                staleF.setAccessible(true);
                MethodHandle getStale = lookup.unreflectGetter(staleF);
                MethodHandle setStale = lookup.unreflectSetter(staleF);
                MethodHandle getAnchor = lookup.unreflect(entityCls.getMethod("getAnchorVec"));
                MethodHandle getRot = lookup.unreflect(entityCls.getMethod("getRotationState"));
                MethodHandle canCollide = lookup.unreflect(entityCls.getMethod("canCollideWith", Entity.class));
                MethodHandle getColliders = lookup.unreflect(contraptionCls.getMethod("getSimplifiedEntityColliders"));
                MethodHandle rotAsMat = lookup.unreflect(rotStateCls.getMethod("asMatrix"));
                MethodHandle rotYaw = lookup.unreflect(rotStateCls.getMethod("getYawOffset"));
                MethodHandle rotVert = lookup.unreflect(rotStateCls.getMethod("hasVerticalRotation"));
                MethodHandle matTransform = lookup.unreflect(matrixCls.getMethod("transform", Vec3.class));
                MethodHandle newObb = lookup.unreflectConstructor(obbCls.getConstructor(AABB.class));
                MethodHandle obbSetRot = lookup.unreflect(obbCls.getMethod("setRotation", matrixCls));
                MethodHandle newList = lookup.unreflectConstructor(collListCls.getConstructor());
                MethodHandle worldToLocal = lookup.unreflect(
                    colliderCls.getMethod("getWorldToLocalTranslation", Entity.class, Vec3.class, matrixCls, float.class));
                MethodHandle collideMany = lookup.unreflect(
                    contObbCls.getMethod("collideMany", collListCls, collListCls, obbCls, Vec3.class, float.class, boolean.class));
                java.lang.reflect.Method collideEntM = colliderCls.getDeclaredMethod("collideEntities", entityCls);
                collideEntM.setAccessible(true);
                MethodHandle collideEnt = lookup.unreflect(collideEntM);

                java.lang.reflect.Field respVecF = respCls.getDeclaredField("collisionResponse");
                respVecF.setAccessible(true);
                java.lang.reflect.Field respLocF = respCls.getDeclaredField("location");
                respLocF.setAccessible(true);
                java.lang.reflect.Field respSurfF = respCls.getDeclaredField("surfaceCollision");
                respSurfF.setAccessible(true);
                java.lang.reflect.Field respTempF = respCls.getDeclaredField("temporalResponse");
                respTempF.setAccessible(true);

                Class<?> carriageCls = null;
                try {
                    carriageCls = Class.forName(
                        "com.simibubi.create.content.trains.entity.CarriageContraptionEntity", false, cl);
                } catch (Throwable ignored) {
                }
                MethodHandle getInteractors = null;
                MethodHandle getBlocks = null;
                MethodHandle getBounce = null;
                MethodHandle getColliding = null;
                try {
                    getInteractors = lookup.unreflect(contraptionCls.getMethod("getInteractors"));
                    getBlocks = lookup.unreflect(contraptionCls.getMethod("getBlocks"));
                    Class<?> blockHelperCls = Class.forName(
                        "com.simibubi.create.foundation.utility.BlockHelper", false, cl);
                    getBounce = lookup.unreflect(blockHelperCls.getMethod("getBounceMultiplier", Block.class));
                    java.lang.reflect.Field collidingF = entityCls.getDeclaredField("collidingEntities");
                    collidingF.setAccessible(true);
                    getColliding = lookup.unreflectGetter(collidingF);
                } catch (Throwable ignored) {
                    getInteractors = null;
                    getBlocks = null;
                    getBounce = null;
                    getColliding = null;
                }

                return new CreateRuntimeHandles(
                    waGet, loadedAttached, queuedAttached, isAliveOrStale, getStale, setStale,
                    getAnchor, getRot, canCollide, getColliders, rotAsMat, rotYaw, rotVert,
                    matTransform, newObb, obbSetRot, newList, worldToLocal, collideMany, collideEnt,
                    lookup.unreflectGetter(respVecF), lookup.unreflectGetter(respLocF),
                    lookup.unreflectGetter(respSurfF), lookup.unreflectGetter(respTempF),
                    entityCls, carriageCls, getInteractors, getBlocks, getBounce, getColliding);
            } catch (Throwable ignored) {
                return null;
            }
        }

        private static final ThreadLocal<Object> WORKER_TEMP_COLLISION_LIST = new ThreadLocal<>();

        static final class SliceList<E> extends AbstractList<E> implements RandomAccess {
            private final E[] array;
            private final int start;
            private final int length;
            int lastReadIndex = -1;

            SliceList(E[] array, int start, int end) {
                this.array = array;
                this.start = start;
                this.length = end - start;
            }

            int resumeAbsoluteIndex() {
                return this.lastReadIndex >= 0 ? this.start + this.lastReadIndex : this.start;
            }

            @Override
            public E get(int index) {
                if (index < 0 || index >= this.length) {
                    throw new IndexOutOfBoundsException(index);
                }
                this.lastReadIndex = index;
                return this.array[this.start + index];
            }

            @Override
            public int size() {
                return this.length;
            }
        }

        static final class PrecomputedCollision {
            final double x;
            final double y;
            final double z;
            final double dx;
            final double dy;
            final double dz;
            final Object response;
            final boolean pureNoHit;

            PrecomputedCollision(double x, double y, double z, double dx, double dy, double dz,
                                 Object response, boolean pureNoHit) {
                this.x = x;
                this.y = y;
                this.z = z;
                this.dx = dx;
                this.dy = dy;
                this.dz = dz;
                this.response = response;
                this.pureNoHit = pureNoHit;
            }

            boolean matchesEntityState(Entity entity) {
                Vec3 dm = entity.getDeltaMovement();
                return entity.getX() == x && entity.getY() == y && entity.getZ() == z
                    && dm.x == dx && dm.y == dy && dm.z == dz;
            }
        }

        private static final class PreparedContraption {
            final Entity contraptionEntity;
            final AABB queryBox;
            final AABB sweptBounds;
            final Vec3 anchorVec;
            final Vec3 contraptionMotion;
            final Object rotMatrix;
            final float yawOffset;
            final boolean canStep;
            final Object simplifiedColliders;
            final boolean workerApplyEligible;
            List<Entity> rawCandidates;
            int pairStart;
            int pairEnd;
            Entity[] hitEntities;
            PrecomputedCollision[] hitResponses;
            int hitCount;
            AABB hitUnionBox;
            Entity[] workerEntities;
            PrecomputedCollision[] workerResponses;
            int workerCount;
            Entity[] hostEntities;
            PrecomputedCollision[] hostResponses;
            int hostCount;

            PreparedContraption(Entity contraptionEntity, AABB queryBox, AABB sweptBounds,
                                Vec3 anchorVec, Vec3 contraptionMotion, Object rotMatrix,
                                float yawOffset, boolean canStep, Object simplifiedColliders,
                                boolean workerApplyEligible) {
                this.contraptionEntity = contraptionEntity;
                this.queryBox = queryBox;
                this.sweptBounds = sweptBounds;
                this.anchorVec = anchorVec;
                this.contraptionMotion = contraptionMotion;
                this.rotMatrix = rotMatrix;
                this.yawOffset = yawOffset;
                this.canStep = canStep;
                this.simplifiedColliders = simplifiedColliders;
                this.workerApplyEligible = workerApplyEligible;
            }
        }

        private record WorkerApplyShard(PreparedContraption contraption, int start, int end) {
        }

        private static final class ActivePrepassContext {
            Entity contraptionEntity;
            List<Entity> candidates;
            Entity[] activeEntities;
            PrecomputedCollision[] activeResponses;
            int activeEnd;
            int nextCursor;
            Entity currentObbEntity;
            boolean workerApplyActive;
            ConcurrentLinkedQueue<Runnable> workerDeferredActions;

            void bind(Entity contraptionEntity, List<Entity> candidates,
                      Entity[] activeEntities, PrecomputedCollision[] activeResponses,
                      int start, int end, boolean workerApply,
                      ConcurrentLinkedQueue<Runnable> deferredActions) {
                this.contraptionEntity = contraptionEntity;
                this.candidates = candidates;
                this.activeEntities = activeEntities;
                this.activeResponses = activeResponses;
                this.activeEnd = end;
                this.nextCursor = start;
                this.currentObbEntity = null;
                this.workerApplyActive = workerApply;
                this.workerDeferredActions = deferredActions;
            }

            void clear() {
                this.contraptionEntity = null;
                this.candidates = null;
                this.activeEntities = null;
                this.activeResponses = null;
                this.activeEnd = 0;
                this.nextCursor = 0;
                this.currentObbEntity = null;
                this.workerApplyActive = false;
                this.workerDeferredActions = null;
            }
        }

        private static final ThreadLocal<ActivePrepassContext> ACTIVE_PREPASS =
            ThreadLocal.withInitial(ActivePrepassContext::new);

        /** Returns true while the calling worker thread is applying disjoint contraption collisions. */
        public static boolean isWorkerApplyActive() {
            return ACTIVE_PREPASS.get().workerApplyActive;
        }

        /** Defers a host-only world-sync action (visibility change or section prune) from a contraption worker. */
        public static boolean deferWorkerPostAction(Runnable action) {
            ActivePrepassContext ctx = ACTIVE_PREPASS.get();
            if (!ctx.workerApplyActive || ctx.workerDeferredActions == null || action == null) {
                return false;
            }
            ctx.workerDeferredActions.add(action);
            return true;
        }

        /** Returns the pre-filtered candidate list for {@code contraptionEntity} if active, else null. */
        public static List<Entity> consumeActiveCandidates(Entity contraptionEntity) {
            ActivePrepassContext ctx = ACTIVE_PREPASS.get();
            if (ctx.contraptionEntity == contraptionEntity && ctx.candidates != null) {
                List<Entity> out = ctx.candidates;
                ctx.candidates = null;
                return out;
            }
            return null;
        }

        /** Records the entity whose OBB collision is about to be evaluated inside collideEntities. */
        public static void setCurrentObbEntity(Entity entity) {
            ActivePrepassContext ctx = ACTIVE_PREPASS.get();
            if (ctx.activeEntities != null) {
                ctx.currentObbEntity = entity;
            }
        }

        /** Returns a valid precomputed OBB CollisionResponse via O(1) cursor lookup, or null on miss. */
        public static Object consumePrecomputedObbResponse() {
            ActivePrepassContext ctx = ACTIVE_PREPASS.get();
            Entity entity = ctx.currentObbEntity;
            ctx.currentObbEntity = null;
            Entity[] ents = ctx.activeEntities;
            PrecomputedCollision[] resps = ctx.activeResponses;
            if (entity == null || ents == null || resps == null) {
                return null;
            }
            int cur = ctx.nextCursor;
            int end = ctx.activeEnd;
            if (cur < end && ents[cur] == entity) {
                ctx.nextCursor = cur + 1;
                PrecomputedCollision cached = resps[cur];
                return cached != null && cached.matchesEntityState(entity) ? cached.response : null;
            }
            for (int i = cur + 1; i < end; i++) {
                if (ents[i] == entity) {
                    ctx.nextCursor = i + 1;
                    PrecomputedCollision cached = resps[i];
                    return cached != null && cached.matchesEntityState(entity) ? cached.response : null;
                }
            }
            return null;
        }

        /** Package-private hook for unit-testing cursor OBB lookup and worker deferred post-action capture. */
        static void bindForTest(Entity contraptionEntity, Entity[] entities, PrecomputedCollision[] responses,
                                int start, int end, boolean workerApply,
                                ConcurrentLinkedQueue<Runnable> deferredActions) {
            ACTIVE_PREPASS.get().bind(contraptionEntity, new SliceList<>(entities, start, end),
                entities, responses, start, end, workerApply, deferredActions);
        }

        static void clearForTest() {
            ACTIVE_PREPASS.get().clear();
        }

        /** Computes which contraption query boxes intersect at least one other contraption's query box. */
        static boolean[] computeBoxOverlaps(AABB[] boxes) {
            int n = boxes.length;
            boolean[] overlaps = new boolean[n];
            for (int i = 0; i < n; i++) {
                AABB a = boxes[i];
                if (a == null) {
                    continue;
                }
                for (int j = i + 1; j < n; j++) {
                    AABB b = boxes[j];
                    if (b != null && a.intersects(b)) {
                        overlaps[i] = true;
                        overlaps[j] = true;
                    }
                }
            }
            return overlaps;
        }

        /** Finds entity IDs appearing in >= 2 overlapping contraptions so overlapping entities always
         * serialize on the host thread; returns null with zero allocations when boxes are disjoint. */
        static IntOpenHashSet findOverlappingEntityIds(AABB[] boxes, Entity[][] entityArrays, int[] counts) {
            int n = boxes.length;
            if (n < 2) {
                return null;
            }
            boolean[] boxOverlaps = computeBoxOverlaps(boxes);
            int overlapBoxes = 0;
            for (int i = 0; i < n; i++) {
                if (boxOverlaps[i] && counts[i] > 0) {
                    overlapBoxes++;
                }
            }
            if (overlapBoxes < 2) {
                return null;
            }
            IntOpenHashSet seen = new IntOpenHashSet(64);
            IntOpenHashSet duplicates = null;
            for (int i = 0; i < n; i++) {
                if (!boxOverlaps[i] || counts[i] == 0) {
                    continue;
                }
                Entity[] ents = entityArrays[i];
                int len = counts[i];
                for (int j = 0; j < len; j++) {
                    Entity e = ents[j];
                    if (e == null) {
                        continue;
                    }
                    int id = e.getId();
                    if (!seen.add(id)) {
                        if (duplicates == null) {
                            duplicates = new IntOpenHashSet(16);
                        }
                        duplicates.add(id);
                    }
                }
            }
            return duplicates;
        }

        private static boolean isPurePhysicsContraption(Object contraption, CreateRuntimeHandles h) {
            if (contraption == null || h.getInteractors == null
                    || h.getBlocks == null || h.getBounceMultiplier == null) {
                return false;
            }
            Boolean cached = PURE_PHYSICS_CACHE.get(contraption);
            if (cached != null) {
                return cached;
            }
            boolean pure = false;
            try {
                Map<?, ?> interactors = (Map<?, ?>) h.getInteractors.invoke(contraption);
                Map<?, ?> blocks = (Map<?, ?>) h.getBlocks.invoke(contraption);
                if (interactors != null && interactors.isEmpty() && blocks != null) {
                    pure = true;
                    for (Object val : blocks.values()) {
                        if (val instanceof StructureTemplate.StructureBlockInfo info) {
                            double bounce = (double) h.getBounceMultiplier.invoke(info.state().getBlock());
                            if (bounce != 0.0D) {
                                pure = false;
                                break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                pure = false;
            }
            PURE_PHYSICS_CACHE.put(contraption, pure);
            return pure;
        }

        /** Computes the tight union AABB over {@code entities[0..count)}, falling back to {@code fallback}
         * if any entity has a null bounding box or returns null when {@code count == 0}. */
        static AABB computeEntityUnionBox(Entity[] entities, int count, AABB fallback) {
            if (entities == null || count <= 0) {
                return null;
            }
            double minX = Double.POSITIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY;
            double minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY;
            double maxY = Double.NEGATIVE_INFINITY;
            double maxZ = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < count; i++) {
                Entity e = entities[i];
                if (e == null) {
                    continue;
                }
                AABB bb = e.getBoundingBox();
                if (bb == null) {
                    return fallback;
                }
                if (bb.minX < minX) minX = bb.minX;
                if (bb.minY < minY) minY = bb.minY;
                if (bb.minZ < minZ) minZ = bb.minZ;
                if (bb.maxX > maxX) maxX = bb.maxX;
                if (bb.maxY > maxY) maxY = bb.maxY;
                if (bb.maxZ > maxZ) maxZ = bb.maxZ;
            }
            return minX <= maxX ? new AABB(minX, minY, minZ, maxX, maxY, maxZ) : fallback;
        }

        /** Returns true iff an entity is safe for disjoint contraption worker collision apply. */
        static boolean isWorkerSafeEntity(Entity e, Class<?> contraptionEntityCls) {
            if (e == null || e instanceof Player || e.isVehicle() || e.isPassenger()) {
                return false;
            }
            if (e instanceof net.minecraft.world.entity.monster.Shulker
                    || e instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                    || e instanceof net.minecraft.world.entity.boss.EnderDragonPart) {
                return false;
            }
            return contraptionEntityCls == null || !contraptionEntityCls.isInstance(e);
        }

        private static boolean isWorkerEligibleContraption(Entity ce, Object contraption, Object colliders,
                                                           CreateRuntimeHandles h) {
            if (colliders == null || h.getCollidingEntities == null) {
                return false;
            }
            if (h.carriageEntityCls != null && h.carriageEntityCls.isInstance(ce)) {
                return false;
            }
            try {
                if (!(h.getCollidingEntities.invoke(ce) instanceof ConcurrentHashMap<?, ?>)) {
                    return false;
                }
            } catch (Throwable ignored) {
                return false;
            }
            return isPurePhysicsContraption(contraption, h);
        }

        /** Executes Create's server-side ContraptionHandler.tick using a read-only parallel pre-pass for
         * broad-phase entity queries and OBB collision math, then applies disjoint pure-physics entity
         * collisions across worker threads before serializing players, trains, and overlaps on the host.
         * Returns false to fail-open to Create's original tick if handles are unavailable. */
        @SuppressWarnings("unchecked")
        public static boolean runParallelServerTick(ServerLevel level, ClassLoader createClassLoader,
                                                    ParallelRangeExecutor parallelExecutor) {
            if (level == null) {
                return false;
            }
            ClassLoader cl = createClassLoader != null
                ? createClassLoader : ContraptionSweptHelper.class.getClassLoader();
            CreateRuntimeHandles h = getCreateHandles(cl);
            if (h == null) {
                return false;
            }
            boolean applyStarted = false;
            long perfHostStart = PrtsPerfSampler.beginSample();
            try {
                Map<Integer, WeakReference<Entity>> map =
                    (Map<Integer, WeakReference<Entity>>) h.worldAttachedGet.invoke(h.loadedContraptionsAttached, level);
                List<Entity> queued =
                    (List<Entity>) h.worldAttachedGet.invoke(h.queuedAdditionsAttached, level);
                if (map == null || queued == null) {
                    return false;
                }
                for (int i = 0, n = queued.size(); i < n; i++) {
                    Entity ce = queued.get(i);
                    if (ce != null) {
                        map.put(ce.getId(), new WeakReference<>(ce));
                    }
                }
                queued.clear();
                if (map.isEmpty()) {
                    return true;
                }
                List<Entity> alive = new ArrayList<>(map.size());
                Iterator<WeakReference<Entity>> it = map.values().iterator();
                while (it.hasNext()) {
                    Entity ce = it.next().get();
                    if (ce == null || !(boolean) h.isAliveOrStale.invoke(ce)) {
                        it.remove();
                        continue;
                    }
                    if (!ce.isAlive()) {
                        int stale = (int) h.getStaleTicks.invoke(ce);
                        h.setStaleTicks.invoke(ce, stale - 1);
                        continue;
                    }
                    alive.add(ce);
                }
                if (alive.isEmpty()) {
                    return true;
                }

                List<PreparedContraption> prepared = new ArrayList<>(alive.size());
                for (int i = 0, n = alive.size(); i < n; i++) {
                    Entity ce = alive.get(i);
                    ContraptionHandles ch = HANDLES.get(ce.getClass());
                    if (ch.getContraption == null || ch.getPrevPositionVec == null) {
                        return false;
                    }
                    Object contraption = ch.getContraption.invoke(ce);
                    AABB entityBox = ce.getBoundingBox();
                    if (contraption == null || entityBox == null) {
                        continue;
                    }
                    AABB envelope = entityBox.inflate(2.0D).expandTowards(0.0D, 32.0D, 0.0D);
                    AABB sweptBounds = computeSweptWorldBounds(ce);
                    AABB queryBox = envelope;
                    if (sweptBounds != null) {
                        if (!envelope.intersects(sweptBounds)) {
                            continue;
                        }
                        queryBox = envelope.intersect(sweptBounds);
                    }
                    Vec3 prevPos = (Vec3) ch.getPrevPositionVec.invoke(ce);
                    Vec3 contraptionMotion = ce.position().subtract(prevPos);
                    Vec3 anchorVec = (Vec3) h.getAnchorVec.invoke(ce);
                    Object rotState = h.getRotationState.invoke(ce);
                    Object rotMatrix = h.rotAsMatrix.invoke(rotState);
                    float yawOffset = (float) h.rotGetYawOffset.invoke(rotState);
                    boolean canStep = !(boolean) h.rotHasVerticalRotation.invoke(rotState);
                    Object colliders = h.getSimplifiedEntityColliders.invoke(contraption);
                    boolean workerEligible = isWorkerEligibleContraption(ce, contraption, colliders, h);
                    prepared.add(new PreparedContraption(ce, queryBox, sweptBounds, anchorVec,
                        contraptionMotion, rotMatrix, yawOffset, canStep, colliders, workerEligible));
                }
                if (prepared.isEmpty()) {
                    return true;
                }

                int pCount = prepared.size();
                RangeConsumer broadPhaseTask = (from, to) -> {
                    for (int i = from; i < to; i++) {
                        PreparedContraption pc = prepared.get(i);
                        pc.rawCandidates = queryCandidatesReadOnly(level, pc, h);
                    }
                };
                if (pCount >= 2 && parallelExecutor != null) {
                    parallelExecutor.execute(pCount, 1, broadPhaseTask);
                } else {
                    broadPhaseTask.run(0, pCount);
                }

                int totalPairs = 0;
                for (int i = 0; i < pCount; i++) {
                    PreparedContraption pc = prepared.get(i);
                    if (pc.simplifiedColliders != null && pc.rawCandidates != null && !pc.rawCandidates.isEmpty()) {
                        pc.pairStart = totalPairs;
                        totalPairs += pc.rawCandidates.size();
                        pc.pairEnd = totalPairs;
                    } else {
                        pc.pairStart = -1;
                        pc.pairEnd = -1;
                    }
                }

                PrecomputedCollision[] pairResults = null;
                if (totalPairs >= PARALLEL_OBB_PAIR_THRESHOLD && parallelExecutor != null) {
                    int[] pairPcIdx = new int[totalPairs];
                    Entity[] pairEntities = new Entity[totalPairs];
                    for (int i = 0; i < pCount; i++) {
                        PreparedContraption pc = prepared.get(i);
                        if (pc.pairStart < 0) {
                            continue;
                        }
                        List<Entity> cands = pc.rawCandidates;
                        int base = pc.pairStart;
                        for (int j = 0, m = cands.size(); j < m; j++) {
                            pairPcIdx[base + j] = i;
                            pairEntities[base + j] = cands.get(j);
                        }
                    }
                    pairResults = new PrecomputedCollision[totalPairs];
                    final PrecomputedCollision[] fOut = pairResults;
                    parallelExecutor.execute(totalPairs, 8, (from, to) -> {
                        Object tempList = WORKER_TEMP_COLLISION_LIST.get();
                        if (tempList == null) {
                            try {
                                tempList = h.newCollisionList.invoke();
                                WORKER_TEMP_COLLISION_LIST.set(tempList);
                            } catch (Throwable ignored) {
                                return;
                            }
                        }
                        for (int k = from; k < to; k++) {
                            Entity e = pairEntities[k];
                            if (e != null && !(e instanceof Player)) {
                                fOut[k] = computeObbCollision(prepared.get(pairPcIdx[k]), e, tempList, h);
                            }
                        }
                    });
                }

                // Parallel per-contraption compaction removes pureNoHit entries lazily (zero allocation when all miss)
                // and computes tight hit-entity union AABBs so adjacent contraptions sharing an entity always overlap.
                final PrecomputedCollision[] fPairResults = pairResults;
                RangeConsumer compactTask = (from, to) -> {
                    for (int i = from; i < to; i++) {
                        PreparedContraption pc = prepared.get(i);
                        List<Entity> raw = pc.rawCandidates;
                        if (raw == null || raw.isEmpty()) {
                            continue;
                        }
                        int m = raw.size();
                        int base = pc.pairStart;
                        boolean hasPrecomputed = fPairResults != null && base >= 0;
                        Entity[] hits = null;
                        PrecomputedCollision[] resps = null;
                        int count = 0;
                        for (int j = 0; j < m; j++) {
                            Entity e = raw.get(j);
                            if (e == null || !e.isAlive()) {
                                continue;
                            }
                            PrecomputedCollision pre = hasPrecomputed ? fPairResults[base + j] : null;
                            if (!(e instanceof Player) && !e.isVehicle()
                                    && pre != null && pre.pureNoHit && pre.matchesEntityState(e)) {
                                continue;
                            }
                            if (hits == null) {
                                int initCap = Math.min(m - j, 32);
                                hits = new Entity[initCap];
                                if (hasPrecomputed) {
                                    resps = new PrecomputedCollision[initCap];
                                }
                            } else if (count == hits.length) {
                                int grown = Math.min(m, hits.length << 1);
                                hits = java.util.Arrays.copyOf(hits, grown);
                                if (resps != null) {
                                    resps = java.util.Arrays.copyOf(resps, grown);
                                }
                            }
                            hits[count] = e;
                            if (resps != null) {
                                resps[count] = pre;
                            }
                            count++;
                        }
                        pc.hitEntities = hits;
                        pc.hitResponses = resps;
                        pc.hitCount = count;
                        pc.hitUnionBox = computeEntityUnionBox(hits, count, pc.queryBox);
                    }
                };
                if (pCount >= 2 && parallelExecutor != null) {
                    parallelExecutor.execute(pCount, 1, compactTask);
                } else {
                    compactTask.run(0, pCount);
                }

                AABB[] boxes = new AABB[pCount];
                Entity[][] hitArrays = new Entity[pCount][];
                int[] hitCounts = new int[pCount];
                for (int i = 0; i < pCount; i++) {
                    PreparedContraption pc = prepared.get(i);
                    boxes[i] = pc.hitUnionBox;
                    hitArrays[i] = pc.hitEntities;
                    hitCounts[i] = pc.hitCount;
                }
                IntOpenHashSet overlapIds = findOverlappingEntityIds(boxes, hitArrays, hitCounts);

                List<WorkerApplyShard> shards = null;
                int totalWorkerEntities = 0;
                for (int i = 0; i < pCount; i++) {
                    PreparedContraption pc = prepared.get(i);
                    int hc = pc.hitCount;
                    if (hc == 0) {
                        continue;
                    }
                    Entity[] hits = pc.hitEntities;
                    PrecomputedCollision[] hResps = pc.hitResponses;
                    if (!pc.workerApplyEligible) {
                        pc.hostEntities = hits;
                        pc.hostResponses = hResps;
                        pc.hostCount = hc;
                        continue;
                    }
                    Entity[] wEnts = new Entity[hc];
                    PrecomputedCollision[] wResps = hResps != null ? new PrecomputedCollision[hc] : null;
                    int wc = 0;
                    Entity[] sEnts = null;
                    PrecomputedCollision[] sResps = null;
                    int sc = 0;
                    for (int j = 0; j < hc; j++) {
                        Entity e = hits[j];
                        boolean canWorker = isWorkerSafeEntity(e, h.contraptionEntityCls)
                            && (overlapIds == null || !overlapIds.contains(e.getId()));
                        if (canWorker) {
                            wEnts[wc] = e;
                            if (wResps != null) {
                                wResps[wc] = hResps[j];
                            }
                            wc++;
                        } else {
                            if (sEnts == null) {
                                sEnts = new Entity[Math.min(hc, 16)];
                                if (hResps != null) {
                                    sResps = new PrecomputedCollision[sEnts.length];
                                }
                            } else if (sc == sEnts.length) {
                                int grown = sEnts.length << 1;
                                sEnts = java.util.Arrays.copyOf(sEnts, grown);
                                if (sResps != null) {
                                    sResps = java.util.Arrays.copyOf(sResps, grown);
                                }
                            }
                            sEnts[sc] = e;
                            if (sResps != null) {
                                sResps[sc] = hResps[j];
                            }
                            sc++;
                        }
                    }
                    pc.workerEntities = wEnts;
                    pc.workerResponses = wResps;
                    pc.workerCount = wc;
                    pc.hostEntities = sEnts;
                    pc.hostResponses = sResps;
                    pc.hostCount = sc;
                    if (wc > 0) {
                        totalWorkerEntities += wc;
                        if (shards == null) {
                            shards = new ArrayList<>(Math.max(pCount, (wc + WORK_SHARD_SIZE - 1) / WORK_SHARD_SIZE));
                        }
                        for (int s = 0; s < wc; s += WORK_SHARD_SIZE) {
                            shards.add(new WorkerApplyShard(pc, s, Math.min(wc, s + WORK_SHARD_SIZE)));
                        }
                    }
                }

                applyStarted = true;
                if (shards != null && !shards.isEmpty()) {
                    if (parallelExecutor != null && (totalWorkerEntities >= WORKER_APPLY_THRESHOLD || shards.size() >= 2)) {
                        final List<WorkerApplyShard> fShards = shards;
                        final ConcurrentLinkedQueue<Runnable> deferredActions = new ConcurrentLinkedQueue<>();
                        final ConcurrentLinkedQueue<WorkerApplyShard> failedShards = new ConcurrentLinkedQueue<>();
                        parallelExecutor.execute(fShards.size(), 1, (from, to) -> {
                            long shardPerfStart = PrtsPerfSampler.beginSample();
                            ActivePrepassContext wCtx = ACTIVE_PREPASS.get();
                            for (int s = from; s < to; s++) {
                                WorkerApplyShard shard = fShards.get(s);
                                PreparedContraption pc = shard.contraption();
                                SliceList<Entity> slice = new SliceList<>(pc.workerEntities, shard.start(), shard.end());
                                wCtx.bind(pc.contraptionEntity, slice,
                                    pc.workerEntities, pc.workerResponses,
                                    shard.start(), shard.end(), true, deferredActions);
                                try {
                                    h.collideEntities.invoke(pc.contraptionEntity);
                                } catch (Throwable t) {
                                    if (t instanceof Error err) {
                                        throw err;
                                    }
                                    int resume = slice.resumeAbsoluteIndex();
                                    if (resume < shard.end()) {
                                        failedShards.add(new WorkerApplyShard(pc, resume, shard.end()));
                                    }
                                } finally {
                                    wCtx.clear();
                                }
                            }
                            if (shardPerfStart != 0L) {
                                PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.CONTRAPTION,
                                    System.nanoTime() - shardPerfStart);
                            }
                        });
                        Runnable post;
                        while ((post = deferredActions.poll()) != null) {
                            try {
                                post.run();
                            } catch (Throwable t) {
                                if (t instanceof Error err) {
                                    throw err;
                                }
                            }
                        }
                        ActivePrepassContext hostCtx = ACTIVE_PREPASS.get();
                        WorkerApplyShard failed;
                        while ((failed = failedShards.poll()) != null) {
                            PreparedContraption pc = failed.contraption();
                            hostCtx.bind(pc.contraptionEntity,
                                new SliceList<>(pc.workerEntities, failed.start(), failed.end()),
                                pc.workerEntities, pc.workerResponses,
                                failed.start(), failed.end(), false, null);
                            try {
                                h.collideEntities.invoke(pc.contraptionEntity);
                            } catch (Throwable t) {
                                if (t instanceof Error err) {
                                    throw err;
                                }
                            } finally {
                                hostCtx.clear();
                            }
                        }
                    } else {
                        ActivePrepassContext hostCtx = ACTIVE_PREPASS.get();
                        for (int s = 0, sn = shards.size(); s < sn; s++) {
                            WorkerApplyShard shard = shards.get(s);
                            PreparedContraption pc = shard.contraption();
                            hostCtx.bind(pc.contraptionEntity,
                                new SliceList<>(pc.workerEntities, shard.start(), shard.end()),
                                pc.workerEntities, pc.workerResponses,
                                shard.start(), shard.end(), false, null);
                            try {
                                h.collideEntities.invoke(pc.contraptionEntity);
                            } catch (Throwable t) {
                                if (t instanceof Error err) {
                                    throw err;
                                }
                            } finally {
                                hostCtx.clear();
                            }
                        }
                    }
                }

                ActivePrepassContext ctx = ACTIVE_PREPASS.get();
                for (int i = 0; i < pCount; i++) {
                    PreparedContraption pc = prepared.get(i);
                    int hc = pc.hostCount;
                    if (hc == 0) {
                        continue;
                    }
                    Entity[] hEnts = pc.hostEntities;
                    PrecomputedCollision[] hResps = pc.hostResponses;
                    Entity[] activeEnts = new Entity[hc];
                    PrecomputedCollision[] activeResps = hResps != null ? new PrecomputedCollision[hc] : null;
                    int activeCount = 0;
                    for (int j = 0; j < hc; j++) {
                        Entity e = hEnts[j];
                        if (e == null || !e.isAlive()) {
                            continue;
                        }
                        if (e instanceof ServerPlayer sp) {
                            resetAboveGroundTickCount(sp);
                            if (sp.isVehicle()) {
                                clearServerPlayerAboveGroundTicks(sp);
                            }
                            continue;
                        }
                        if (e.isVehicle()) {
                            clearServerPlayerAboveGroundTicks(e);
                        }
                        activeEnts[activeCount] = e;
                        if (activeResps != null) {
                            activeResps[activeCount] = hResps[j];
                        }
                        activeCount++;
                    }
                    if (activeCount == 0) {
                        continue;
                    }
                    ctx.bind(pc.contraptionEntity, new SliceList<>(activeEnts, 0, activeCount),
                        activeEnts, activeResps, 0, activeCount, false, null);
                    try {
                        h.collideEntities.invoke(pc.contraptionEntity);
                    } catch (Throwable t) {
                        if (t instanceof Error err) {
                            throw err;
                        }
                    } finally {
                        ctx.clear();
                    }
                }
                return true;
            } catch (Throwable t) {
                if (t instanceof Error err) {
                    throw err;
                }
                return applyStarted;
            } finally {
                if (perfHostStart != 0L) {
                    PrtsPerfSampler.recordPhase(PrtsPerfSampler.Phase.CONTRAPTION,
                        System.nanoTime() - perfHostStart);
                }
            }
        }

        private static List<Entity> queryCandidatesReadOnly(
                ServerLevel level, PreparedContraption pc, CreateRuntimeHandles h) {
            Entity ce = pc.contraptionEntity;
            AABB swept = pc.sweptBounds;
            var tickRate = level.tickRateManager();
            return level.getEntitiesOfClass(Entity.class, pc.queryBox, candidate -> {
                if (candidate == null || !candidate.isAlive() || tickRate.isEntityFrozen(candidate)) {
                    return false;
                }
                try {
                    if (!(boolean) h.canCollideWith.invoke(ce, candidate)) {
                        return false;
                    }
                } catch (Throwable ignored) {
                    return false;
                }
                if (candidate instanceof ServerPlayer || candidate.isVehicle()) {
                    return true;
                }
                if (swept == null) {
                    return true;
                }
                AABB eb = candidate.getBoundingBox();
                if (eb == null) {
                    return true;
                }
                Vec3 dm = candidate.getDeltaMovement();
                return swept.intersects(eb.expandTowards(dm.x, dm.y, dm.z).inflate(0.5D));
            });
        }

        private static PrecomputedCollision computeObbCollision(
                PreparedContraption pc, Entity entity, Object tempList, CreateRuntimeHandles h) {
            try {
                double ex = entity.getX();
                double ey = entity.getY();
                double ez = entity.getZ();
                AABB eb = entity.getBoundingBox();
                Vec3 dm = entity.getDeltaMovement();
                if (eb == null || dm == null) {
                    return null;
                }
                Vec3 localPos = (Vec3) h.getWorldToLocalTranslation.invoke(
                    entity, pc.anchorVec, pc.rotMatrix, pc.yawOffset);
                Vec3 localMotion = (Vec3) h.matrixTransform.invoke(
                    pc.rotMatrix, dm.subtract(pc.contraptionMotion));
                AABB localBB = eb.move(localPos).inflate(1.0E-7D);
                Object obb = h.newOrientedBB.invoke(localBB);
                h.obbSetRotation.invoke(obb, pc.rotMatrix);
                Object resp = h.collideMany.invoke(
                    pc.simplifiedColliders, tempList, obb, localMotion, entity.maxUpStep(), pc.canStep);
                if (resp == null) {
                    return null;
                }
                Vec3 respVec = (Vec3) h.respCollisionResponse.invoke(resp);
                Vec3 respLoc = (Vec3) h.respLocation.invoke(resp);
                boolean surf = (boolean) h.respSurfaceCollision.invoke(resp);
                double tempResp = (double) h.respTemporalResponse.invoke(resp);
                boolean pureNoHit = !surf
                    && tempResp == 1.0D
                    && Vec3.ZERO.equals(respVec)
                    && Vec3.ZERO.equals(respLoc);
                return new PrecomputedCollision(ex, ey, ez, dm.x, dm.y, dm.z, resp, pureNoHit);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /** Creates an idempotent null-key-safe ConcurrentHashMap. */
    @SuppressWarnings("unchecked")
    public static <K, V> NullSafeConcurrentMap<K, V> newNullSafeConcurrentMap(
        Map<? extends K, ? extends V> initial) {
        if (initial instanceof NullSafeConcurrentMap<?, ?> existing) {
            return (NullSafeConcurrentMap<K, V>) existing;
        }
        return new NullSafeConcurrentMap<>(initial);
    }

    /** ConcurrentHashMap that tolerates null keys/values like HashMap without throwing NPE. */
    public static class NullSafeConcurrentMap<K, V> extends ConcurrentHashMap<K, V> {

        public NullSafeConcurrentMap() {
            super();
        }

        public NullSafeConcurrentMap(Map<? extends K, ? extends V> initial) {
            super();
            if (initial != null && !initial.isEmpty()) {
                for (Map.Entry<? extends K, ? extends V> e : initial.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        super.put(e.getKey(), e.getValue());
                    }
                }
            }
        }

        @Override
        public V get(Object key) {
            return key == null ? null : super.get(key);
        }

        @Override
        public V getOrDefault(Object key, V defaultValue) {
            return key == null ? defaultValue : super.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean containsKey(Object key) {
            return key != null && super.containsKey(key);
        }

        @Override
        public boolean containsValue(Object value) {
            return value != null && super.containsValue(value);
        }

        @Override
        public V remove(Object key) {
            return key == null ? null : super.remove(key);
        }

        @Override
        public boolean remove(Object key, Object value) {
            return key != null && value != null && super.remove(key, value);
        }

        @Override
        public V put(K key, V value) {
            return (key == null || value == null) ? null : super.put(key, value);
        }

        @Override
        public V putIfAbsent(K key, V value) {
            return (key == null || value == null) ? null : super.putIfAbsent(key, value);
        }

        @Override
        public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
            return (key == null || mappingFunction == null) ? null : super.computeIfAbsent(key, mappingFunction);
        }

        @Override
        public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return (key == null || remappingFunction == null) ? null : super.computeIfPresent(key, remappingFunction);
        }

        @Override
        public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return (key == null || remappingFunction == null) ? null : super.compute(key, remappingFunction);
        }

        @Override
        public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
            return (key == null || value == null || remappingFunction == null)
                ? null : super.merge(key, value, remappingFunction);
        }

        @Override
        public V replace(K key, V value) {
            return (key == null || value == null) ? null : super.replace(key, value);
        }

        @Override
        public boolean replace(K key, V oldValue, V newValue) {
            return key != null && oldValue != null && newValue != null && super.replace(key, oldValue, newValue);
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> m) {
            if (m == null) {
                return;
            }
            for (Map.Entry<? extends K, ? extends V> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    put(e.getKey(), e.getValue());
                }
            }
        }
    }

    /** Creates an idempotent null-safe nested concurrent map whose inner Map values are NullSafeConcurrentMap. */
    @SuppressWarnings("unchecked")
    public static <K, K2, V2> ConcurrentNestedMap<K, K2, V2> newConcurrentNestedMap(
        Map<? extends K, ? extends Map<K2, V2>> initial) {
        if (initial instanceof ConcurrentNestedMap<?, ?, ?> existing) {
            return (ConcurrentNestedMap<K, K2, V2>) existing;
        }
        return new ConcurrentNestedMap<>(initial);
    }

    /** Null-safe ConcurrentHashMap that upgrades inserted or computed inner Map values to NullSafeConcurrentMap. */
    public static final class ConcurrentNestedMap<K, K2, V2> extends NullSafeConcurrentMap<K, Map<K2, V2>> {

        public ConcurrentNestedMap(Map<? extends K, ? extends Map<K2, V2>> initial) {
            super();
            if (initial != null && !initial.isEmpty()) {
                for (Map.Entry<? extends K, ? extends Map<K2, V2>> e : initial.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        super.put(e.getKey(), wrapInner(e.getValue()));
                    }
                }
            }
        }

        private static <K2, V2> Map<K2, V2> wrapInner(Map<K2, V2> value) {
            if (value == null || value instanceof NullSafeConcurrentMap<?, ?>) {
                return value;
            }
            return new NullSafeConcurrentMap<>(value);
        }

        @Override
        public Map<K2, V2> put(K key, Map<K2, V2> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.put(key, wrapInner(value));
        }

        @Override
        public Map<K2, V2> putIfAbsent(K key, Map<K2, V2> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.putIfAbsent(key, wrapInner(value));
        }

        @Override
        public Map<K2, V2> computeIfAbsent(K key, Function<? super K, ? extends Map<K2, V2>> mappingFunction) {
            if (key == null || mappingFunction == null) {
                return null;
            }
            return super.computeIfAbsent(key, k -> wrapInner(mappingFunction.apply(k)));
        }

        @Override
        public Map<K2, V2> computeIfPresent(
            K key, BiFunction<? super K, ? super Map<K2, V2>, ? extends Map<K2, V2>> remappingFunction) {
            if (key == null || remappingFunction == null) {
                return null;
            }
            return super.computeIfPresent(key, (k, v) -> wrapInner(remappingFunction.apply(k, v)));
        }

        @Override
        public Map<K2, V2> compute(
            K key, BiFunction<? super K, ? super Map<K2, V2>, ? extends Map<K2, V2>> remappingFunction) {
            if (key == null || remappingFunction == null) {
                return null;
            }
            return super.compute(key, (k, v) -> wrapInner(remappingFunction.apply(k, v)));
        }

        @Override
        public Map<K2, V2> merge(
            K key, Map<K2, V2> value,
            BiFunction<? super Map<K2, V2>, ? super Map<K2, V2>, ? extends Map<K2, V2>> remappingFunction) {
            if (key == null || value == null || remappingFunction == null) {
                return null;
            }
            return super.merge(key, wrapInner(value), (a, b) -> wrapInner(remappingFunction.apply(a, b)));
        }

        @Override
        public Map<K2, V2> replace(K key, Map<K2, V2> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.replace(key, wrapInner(value));
        }

        @Override
        public boolean replace(K key, Map<K2, V2> oldValue, Map<K2, V2> newValue) {
            return key != null && oldValue != null && newValue != null
                && super.replace(key, oldValue, wrapInner(newValue));
        }

        @Override
        public void putAll(Map<? extends K, ? extends Map<K2, V2>> m) {
            if (m == null) {
                return;
            }
            for (Map.Entry<? extends K, ? extends Map<K2, V2>> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    super.put(e.getKey(), wrapInner(e.getValue()));
                }
            }
        }
    }

    /** Creates an idempotent lock-free weak-key concurrent map tolerant of null keys and values. */
    @SuppressWarnings("unchecked")
    public static <K, V> Map<K, V> newWeakKeyNullSafeConcurrentMap(Map<? extends K, ? extends V> initial) {
        if (initial instanceof WeakKeyNullSafeConcurrentMap<?, ?> existing) {
            return (Map<K, V>) existing;
        }
        return new WeakKeyNullSafeConcurrentMap<>(initial);
    }

    /** Creates a lock-free weak-key map whose level-2 and level-3 inner maps auto-upgrade to concurrent maps. */
    public static <K, K2, K3, V3> Map<K, Map<K2, Map<K3, V3>>> newWeakKeyDoubleNestedConcurrentMap() {
        return new WeakKeyDoubleNestedConcurrentMap<>(null);
    }

    /** Creates an idempotent lock-free weak-key double-nested concurrent map preserving existing entries. */
    @SuppressWarnings("unchecked")
    public static <K, K2, K3, V3> Map<K, Map<K2, Map<K3, V3>>> newWeakKeyDoubleNestedConcurrentMap(
        Map<? extends K, ? extends Map<K2, Map<K3, V3>>> initial) {
        if ((Object) initial instanceof WeakKeyDoubleNestedConcurrentMap<?, ?, ?, ?> existing) {
            return (Map<K, Map<K2, Map<K3, V3>>>) existing;
        }
        return new WeakKeyDoubleNestedConcurrentMap<>(initial);
    }

    /** Lock-free weak-key ConcurrentMap backed by Guava MapMaker with null-key/value guards. */
    public static class WeakKeyNullSafeConcurrentMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V> {

        private final ConcurrentMap<K, V> delegate = new MapMaker().weakKeys().makeMap();

        public WeakKeyNullSafeConcurrentMap(Map<? extends K, ? extends V> initial) {
            if (initial != null && !initial.isEmpty()) {
                for (Map.Entry<? extends K, ? extends V> e : initial.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        delegate.put(e.getKey(), e.getValue());
                    }
                }
            }
        }

        @Override
        public V get(Object key) {
            return key == null ? null : delegate.get(key);
        }

        @Override
        public V getOrDefault(Object key, V defaultValue) {
            return key == null ? defaultValue : delegate.getOrDefault(key, defaultValue);
        }

        @Override
        public boolean containsKey(Object key) {
            return key != null && delegate.containsKey(key);
        }

        @Override
        public boolean containsValue(Object value) {
            return value != null && delegate.containsValue(value);
        }

        @Override
        public V put(K key, V value) {
            return (key == null || value == null) ? null : delegate.put(key, value);
        }

        @Override
        public V putIfAbsent(K key, V value) {
            return (key == null || value == null) ? null : delegate.putIfAbsent(key, value);
        }

        @Override
        public V remove(Object key) {
            return key == null ? null : delegate.remove(key);
        }

        @Override
        public boolean remove(Object key, Object value) {
            return key != null && value != null && delegate.remove(key, value);
        }

        @Override
        public V replace(K key, V value) {
            return (key == null || value == null) ? null : delegate.replace(key, value);
        }

        @Override
        public boolean replace(K key, V oldValue, V newValue) {
            return key != null && oldValue != null && newValue != null && delegate.replace(key, oldValue, newValue);
        }

        @Override
        public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
            return (key == null || mappingFunction == null) ? null : delegate.computeIfAbsent(key, mappingFunction);
        }

        @Override
        public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return (key == null || remappingFunction == null) ? null : delegate.computeIfPresent(key, remappingFunction);
        }

        @Override
        public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
            return (key == null || remappingFunction == null) ? null : delegate.compute(key, remappingFunction);
        }

        @Override
        public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
            return (key == null || value == null || remappingFunction == null)
                ? null : delegate.merge(key, value, remappingFunction);
        }

        @Override
        public void putAll(Map<? extends K, ? extends V> m) {
            if (m == null) {
                return;
            }
            for (Map.Entry<? extends K, ? extends V> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    put(e.getKey(), e.getValue());
                }
            }
        }

        @Override
        public int size() {
            return delegate.size();
        }

        @Override
        public boolean isEmpty() {
            return delegate.isEmpty();
        }

        @Override
        public void clear() {
            delegate.clear();
        }

        @Override
        public Set<K> keySet() {
            return delegate.keySet();
        }

        @Override
        public Collection<V> values() {
            return delegate.values();
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return delegate.entrySet();
        }

        @Override
        public void forEach(BiConsumer<? super K, ? super V> action) {
            delegate.forEach(action);
        }
    }

    /** Weak-key concurrent map upgrading level-2 maps to ConcurrentNestedMap and level-3 maps to NullSafeConcurrentMap. */
    public static final class WeakKeyDoubleNestedConcurrentMap<K, K2, K3, V3>
        extends WeakKeyNullSafeConcurrentMap<K, Map<K2, Map<K3, V3>>> {

        public WeakKeyDoubleNestedConcurrentMap(Map<? extends K, ? extends Map<K2, Map<K3, V3>>> initial) {
            super(null);
            if (initial != null && !initial.isEmpty()) {
                for (Map.Entry<? extends K, ? extends Map<K2, Map<K3, V3>>> e : initial.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        super.put(e.getKey(), wrapLevel2(e.getValue()));
                    }
                }
            }
        }

        private static <K2, K3, V3> Map<K2, Map<K3, V3>> wrapLevel2(Map<K2, Map<K3, V3>> value) {
            if (value == null || value instanceof ConcurrentNestedMap<?, ?, ?>) {
                return value;
            }
            return new ConcurrentNestedMap<>(value);
        }

        @Override
        public Map<K2, Map<K3, V3>> put(K key, Map<K2, Map<K3, V3>> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.put(key, wrapLevel2(value));
        }

        @Override
        public Map<K2, Map<K3, V3>> putIfAbsent(K key, Map<K2, Map<K3, V3>> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.putIfAbsent(key, wrapLevel2(value));
        }

        @Override
        public Map<K2, Map<K3, V3>> computeIfAbsent(
            K key, Function<? super K, ? extends Map<K2, Map<K3, V3>>> mappingFunction) {
            if (key == null || mappingFunction == null) {
                return null;
            }
            return super.computeIfAbsent(key, k -> wrapLevel2(mappingFunction.apply(k)));
        }

        @Override
        public Map<K2, Map<K3, V3>> computeIfPresent(
            K key, BiFunction<? super K, ? super Map<K2, Map<K3, V3>>, ? extends Map<K2, Map<K3, V3>>> fn) {
            if (key == null || fn == null) {
                return null;
            }
            return super.computeIfPresent(key, (k, v) -> wrapLevel2(fn.apply(k, v)));
        }

        @Override
        public Map<K2, Map<K3, V3>> compute(
            K key, BiFunction<? super K, ? super Map<K2, Map<K3, V3>>, ? extends Map<K2, Map<K3, V3>>> fn) {
            if (key == null || fn == null) {
                return null;
            }
            return super.compute(key, (k, v) -> wrapLevel2(fn.apply(k, v)));
        }

        @Override
        public Map<K2, Map<K3, V3>> merge(
            K key, Map<K2, Map<K3, V3>> value,
            BiFunction<? super Map<K2, Map<K3, V3>>, ? super Map<K2, Map<K3, V3>>, ? extends Map<K2, Map<K3, V3>>> fn) {
            if (key == null || value == null || fn == null) {
                return null;
            }
            return super.merge(key, wrapLevel2(value), (a, b) -> wrapLevel2(fn.apply(a, b)));
        }

        @Override
        public Map<K2, Map<K3, V3>> replace(K key, Map<K2, Map<K3, V3>> value) {
            if (key == null || value == null) {
                return null;
            }
            return super.replace(key, wrapLevel2(value));
        }

        @Override
        public boolean replace(K key, Map<K2, Map<K3, V3>> oldValue, Map<K2, Map<K3, V3>> newValue) {
            return key != null && oldValue != null && newValue != null
                && super.replace(key, oldValue, wrapLevel2(newValue));
        }

        @Override
        public void putAll(Map<? extends K, ? extends Map<K2, Map<K3, V3>>> m) {
            if (m == null) {
                return;
            }
            for (Map.Entry<? extends K, ? extends Map<K2, Map<K3, V3>>> e : m.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    super.put(e.getKey(), wrapLevel2(e.getValue()));
                }
            }
        }
    }

    /** Per-level tick-scoped concurrent cache mapping network UUIDs to integer counts. */
    public static final class TickScopedUuidIntCache {

        private final AtomicLong tick = new AtomicLong(Long.MIN_VALUE);
        private volatile ConcurrentHashMap<UUID, Integer> counts = new ConcurrentHashMap<>();

        /** Returns the concurrent map for {@code gameTime}, resetting once per new tick. */
        public ConcurrentHashMap<UUID, Integer> mapForTick(long gameTime) {
            long prev = this.tick.get();
            if (prev != gameTime && this.tick.compareAndSet(prev, gameTime)) {
                this.counts = new ConcurrentHashMap<>();
            }
            return this.counts;
        }
    }

    private static final String CREATE_PACKAGE_ORDER_WITH_CRAFTS_CLASS =
        "com.simibubi.create.content.logistics.stockTicker.PackageOrderWithCrafts";
    private static final Object CFC_PATTERN_INIT_LOCK = new Object();
    private static volatile boolean cfcPatternHandlesResolved;
    private static volatile MethodHandle cfcOrderOrderedStacks;
    private static volatile MethodHandle cfcPackageOrderStacks;
    private static volatile MethodHandle cfcBigStackItemGetter;
    private static volatile MethodHandle cfcIsProductionPattern;

    private static final Object CLC_PLAN_SCOPE_INIT_LOCK = new Object();
    private static volatile boolean clcPlanScopeResolved;
    private static volatile MethodHandle clcPlanScopeCurrent;
    private static volatile MethodHandle clcPlanScopeRun;

    /** Returns true when a Create PackageOrderWithCrafts contains any Factory Controller
     * ProductionPatternItem stack; returns false if unavailable or if no pattern is present. */
    public static boolean containsCfcProductionPattern(Object order) {
        if (order == null
            || !CREATE_PACKAGE_ORDER_WITH_CRAFTS_CLASS.equals(order.getClass().getName())) {
            return false;
        }
        ensureCfcPatternHandles(order.getClass());
        MethodHandle orderedStacks = cfcOrderOrderedStacks;
        MethodHandle orderStacks = cfcPackageOrderStacks;
        MethodHandle stackGetter = cfcBigStackItemGetter;
        MethodHandle isPattern = cfcIsProductionPattern;
        if (orderedStacks == null || orderStacks == null || stackGetter == null || isPattern == null) {
            return false;
        }
        try {
            Object packageOrder = orderedStacks.invokeExact(order);
            if (packageOrder == null) {
                return false;
            }
            List<?> stacks = (List<?>) orderStacks.invokeExact(packageOrder);
            if (stacks == null || stacks.isEmpty()) {
                return false;
            }
            for (int i = 0, n = stacks.size(); i < n; i++) {
                Object big = stacks.get(i);
                if (big == null) {
                    continue;
                }
                Object stack = stackGetter.invokeExact(big);
                if (stack != null && (boolean) isPattern.invokeExact(stack)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            return false;
        }
        return false;
    }

    /** Captures the calling thread's Create: Logistics Control PlanScope, or null if absent. */
    public static Object captureClcPlanScope() {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        return captureClcPlanScope(cl != null ? cl : PrtsModConcurrency.class.getClassLoader());
    }

    /** Captures the calling thread's Create: Logistics Control PlanScope using {@code loaderHint}. */
    public static Object captureClcPlanScope(ClassLoader loaderHint) {
        ensureClcPlanScopeHandles(loaderHint);
        MethodHandle current = clcPlanScopeCurrent;
        if (current == null) {
            return null;
        }
        try {
            return current.invokeExact();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Executes {@code action} inside a previously captured CLC PlanScope, or directly if null. */
    public static void runWithClcPlanScope(Object plan, Runnable action) {
        if (action == null) {
            return;
        }
        if (plan == null) {
            action.run();
            return;
        }
        ensureClcPlanScopeHandles(plan.getClass().getClassLoader());
        MethodHandle run = clcPlanScopeRun;
        if (run == null) {
            action.run();
            return;
        }
        try {
            run.invokeExact(plan, action);
        } catch (RuntimeException | Error ex) {
            throw ex;
        } catch (Throwable ex) {
            throw new RuntimeException(ex);
        }
    }

    private static void ensureClcPlanScopeHandles(ClassLoader loaderHint) {
        if (clcPlanScopeResolved) {
            return;
        }
        synchronized (CLC_PLAN_SCOPE_INIT_LOCK) {
            if (clcPlanScopeResolved) {
                return;
            }
            try {
                ClassLoader cl = loaderHint != null
                    ? loaderHint : PrtsModConcurrency.class.getClassLoader();
                Class<?> scopeCls = Class.forName(
                    "io.github.nbcss.logisticscontrol.order.PlanScope", false, cl);
                Class<?> planCls = Class.forName(
                    "io.github.nbcss.logisticscontrol.filter.FilterPlan", false, cl);
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                clcPlanScopeCurrent = lookup.unreflect(scopeCls.getMethod("current"))
                    .asType(MethodType.methodType(Object.class));
                clcPlanScopeRun = lookup.unreflect(scopeCls.getMethod("run", planCls, Runnable.class))
                    .asType(MethodType.methodType(void.class, Object.class, Runnable.class));
            } catch (Throwable ignored) {
                clcPlanScopeCurrent = null;
                clcPlanScopeRun = null;
            } finally {
                clcPlanScopeResolved = true;
            }
        }
    }

    private static void ensureCfcPatternHandles(Class<?> orderClass) {
        if (cfcPatternHandlesResolved) {
            return;
        }
        synchronized (CFC_PATTERN_INIT_LOCK) {
            if (cfcPatternHandlesResolved) {
                return;
            }
            try {
                ClassLoader loader = orderClass.getClassLoader();
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                java.lang.reflect.Method mOrdered = orderClass.getMethod("orderedStacks");
                Class<?> pkgOrderCls = mOrdered.getReturnType();
                java.lang.reflect.Method mStacks = pkgOrderCls.getMethod("stacks");
                Class<?> bigStackCls = Class.forName(
                    "com.simibubi.create.content.logistics.BigItemStack", false, loader);
                java.lang.reflect.Field fStack = bigStackCls.getField("stack");
                Class<?> patternItemCls = Class.forName(
                    "io.github.nbcss.createfactorycontroller.content.item.ProductionPatternItem", false, loader);
                java.lang.reflect.Method mIsPattern = patternItemCls.getMethod("isPattern", fStack.getType());

                cfcOrderOrderedStacks = lookup.unreflect(mOrdered)
                    .asType(MethodType.methodType(Object.class, Object.class));
                cfcPackageOrderStacks = lookup.unreflect(mStacks)
                    .asType(MethodType.methodType(List.class, Object.class));
                cfcBigStackItemGetter = lookup.unreflectGetter(fStack)
                    .asType(MethodType.methodType(Object.class, Object.class));
                cfcIsProductionPattern = lookup.unreflect(mIsPattern)
                    .asType(MethodType.methodType(boolean.class, Object.class));
            } catch (Throwable ignored) {
                cfcOrderOrderedStacks = null;
                cfcPackageOrderStacks = null;
                cfcBigStackItemGetter = null;
                cfcIsProductionPattern = null;
            } finally {
                cfcPatternHandlesResolved = true;
            }
        }
    }

    /** Copy-on-write staging list whose mutations and atomic drain serialize on a shared mutex so
     * concurrent iterators never throw ConcurrentModificationException and drains never lose items. */
    public static final class LockedSnapshotStagingList<E> extends CopyOnWriteArrayList<E> {

        private final Object lock;

        public LockedSnapshotStagingList(Object lock, Collection<? extends E> initial) {
            this.lock = lock;
            if (initial != null && !initial.isEmpty()) {
                super.addAll(initial);
            }
        }

        public List<E> drainAtomically() {
            if (super.isEmpty()) {
                return null;
            }
            synchronized (this.lock) {
                if (super.isEmpty()) {
                    return null;
                }
                List<E> drained = new ArrayList<>(this);
                super.clear();
                return drained;
            }
        }

        @Override
        public boolean add(E e) {
            synchronized (this.lock) {
                return super.add(e);
            }
        }

        @Override
        public void add(int index, E element) {
            synchronized (this.lock) {
                super.add(index, element);
            }
        }

        @Override
        public boolean addAll(Collection<? extends E> c) {
            synchronized (this.lock) {
                return super.addAll(c);
            }
        }

        @Override
        public boolean addAll(int index, Collection<? extends E> c) {
            synchronized (this.lock) {
                return super.addAll(index, c);
            }
        }

        @Override
        public E set(int index, E element) {
            synchronized (this.lock) {
                return super.set(index, element);
            }
        }

        @Override
        public E remove(int index) {
            synchronized (this.lock) {
                return super.remove(index);
            }
        }

        @Override
        public boolean remove(Object o) {
            synchronized (this.lock) {
                return super.remove(o);
            }
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            synchronized (this.lock) {
                return super.removeAll(c);
            }
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            synchronized (this.lock) {
                return super.retainAll(c);
            }
        }

        @Override
        public boolean removeIf(Predicate<? super E> filter) {
            synchronized (this.lock) {
                return super.removeIf(filter);
            }
        }

        @Override
        public void clear() {
            synchronized (this.lock) {
                super.clear();
            }
        }
    }

    /** Mutable item list whose mutations and iterator removals serialize on a shared mutex while
     * offering lock-free-callback snapshots for concurrent readers and forEach callers. */
    public static final class LockedBeltItemsList<E> extends ArrayList<E> {

        private final Object lock;

        public LockedBeltItemsList(Object lock, Collection<? extends E> initial) {
            this.lock = lock;
            if (initial != null && !initial.isEmpty()) {
                super.addAll(initial);
            }
        }

        public Iterator<E> snapshotIterator() {
            synchronized (this.lock) {
                if (super.isEmpty()) {
                    return Collections.emptyIterator();
                }
                return new ArrayList<>(this).iterator();
            }
        }

        @Override
        public void forEach(Consumer<? super E> action) {
            Object[] snapshot;
            synchronized (this.lock) {
                if (super.isEmpty()) {
                    return;
                }
                snapshot = super.toArray();
            }
            for (Object item : snapshot) {
                @SuppressWarnings("unchecked")
                E typed = (E) item;
                action.accept(typed);
            }
        }

        @Override
        public boolean add(E e) {
            synchronized (this.lock) {
                return super.add(e);
            }
        }

        @Override
        public void add(int index, E element) {
            synchronized (this.lock) {
                super.add(index, element);
            }
        }

        @Override
        public boolean addAll(Collection<? extends E> c) {
            synchronized (this.lock) {
                return super.addAll(c);
            }
        }

        @Override
        public boolean addAll(int index, Collection<? extends E> c) {
            synchronized (this.lock) {
                return super.addAll(index, c);
            }
        }

        @Override
        public E set(int index, E element) {
            synchronized (this.lock) {
                return super.set(index, element);
            }
        }

        @Override
        public E remove(int index) {
            synchronized (this.lock) {
                return super.remove(index);
            }
        }

        @Override
        public boolean remove(Object o) {
            synchronized (this.lock) {
                return super.remove(o);
            }
        }

        @Override
        public boolean removeAll(Collection<?> c) {
            synchronized (this.lock) {
                return super.removeAll(c);
            }
        }

        @Override
        public boolean retainAll(Collection<?> c) {
            synchronized (this.lock) {
                return super.retainAll(c);
            }
        }

        @Override
        public boolean removeIf(Predicate<? super E> filter) {
            synchronized (this.lock) {
                return super.removeIf(filter);
            }
        }

        @Override
        public void clear() {
            synchronized (this.lock) {
                super.clear();
            }
        }

        @Override
        public Iterator<E> iterator() {
            Iterator<E> delegate = super.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return delegate.hasNext();
                }

                @Override
                public E next() {
                    return delegate.next();
                }

                @Override
                public void remove() {
                    synchronized (lock) {
                        delegate.remove();
                    }
                }
            };
        }

        @Override
        public ListIterator<E> listIterator() {
            return wrapListIterator(super.listIterator());
        }

        @Override
        public ListIterator<E> listIterator(int index) {
            return wrapListIterator(super.listIterator(index));
        }

        private ListIterator<E> wrapListIterator(ListIterator<E> delegate) {
            return new ListIterator<>() {
                @Override
                public boolean hasNext() {
                    return delegate.hasNext();
                }

                @Override
                public E next() {
                    return delegate.next();
                }

                @Override
                public boolean hasPrevious() {
                    return delegate.hasPrevious();
                }

                @Override
                public E previous() {
                    return delegate.previous();
                }

                @Override
                public int nextIndex() {
                    return delegate.nextIndex();
                }

                @Override
                public int previousIndex() {
                    return delegate.previousIndex();
                }

                @Override
                public void remove() {
                    synchronized (lock) {
                        delegate.remove();
                    }
                }

                @Override
                public void set(E e) {
                    synchronized (lock) {
                        delegate.set(e);
                    }
                }

                @Override
                public void add(E e) {
                    synchronized (lock) {
                        delegate.add(e);
                    }
                }
            };
        }
    }

    /** Bridge exposing per-cycle belt processing state on Create PressingBehaviour so one-tick
     * cross-boundary order flips cannot miss the single-tick runningTicks == 120 impact window. */
    public interface PressBeltCycleBridge {
        void prts$markBeltProcessedInCycle();

        boolean prts$isMissedBeltImpactTick();
    }
}
