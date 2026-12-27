/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectFunction;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.AbstractObject2IntMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Random;
import java.util.Set;
import java.util.SortedMap;
import java.util.Spliterator;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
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
import net.minecraft.world.item.ItemStack;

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
}
