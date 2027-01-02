/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import com.google.common.collect.ImmutableList;
import it.unimi.dsi.fastutil.ints.AbstractInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntArraySet;
import it.unimi.dsi.fastutil.ints.IntSet;
import it.unimi.dsi.fastutil.ints.IntSets;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.AbstractList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Tracks entity subclasses that override hard-collision predicates so section collision queries
 * skip dense non-collidable clusters such as item piles in O(1) while preserving exact vanilla
 * and modded collision semantics. */
public final class EntityCollisionIndex {

    public static final EntityAccess[] EMPTY = new EntityAccess[0];
    public static final Object[] EMPTY_OBJECTS = new Object[0];

    private static final ClassValue<Boolean> USES_IDENTITY_EQUALS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("equals", Object.class).getDeclaringClass() == Object.class;
            } catch (NoSuchMethodException | LinkageError | SecurityException ignored) {
                return Boolean.FALSE;
            }
        }
    };

    /** Returns true when {@code value}'s runtime class inherits {@link Object#equals(Object)} unchanged. */
    public static boolean usesIdentityEquals(@Nullable Object value) {
        return value != null && USES_IDENTITY_EQUALS.get(value.getClass());
    }

    /** Immutable type-to-view cache entry published via a single volatile reference. */
    public record SubViewCache(Class<?> type, Collection<?> view) {
    }

    /** Duck bridge on ClassInstanceMultiMap exposing zero-allocation typed bucket snapshots. */
    public interface ClassBucketBridge {
        @Nullable
        Object[] prts$findBucketSnapshot(Class<?> clazz);
    }

    private static final ClassValue<Boolean> MAY_BE_COLLIDED_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Entity.class.isAssignableFrom(type)) {
                return Boolean.TRUE;
            }
            return overridesMethodBeforeEntity(type, "canBeCollidedWith");
        }
    };

    private static final ClassValue<Boolean> USES_DEFAULT_CAN_COLLIDE_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Entity.class.isAssignableFrom(type)) {
                return Boolean.FALSE;
            }
            return !overridesMethodBeforeEntity(type, "canCollideWith", Entity.class);
        }
    };

    private static boolean overridesMethodBeforeEntity(Class<?> type, String name, Class<?>... params) {
        for (Class<?> cur = type; cur != null && cur != Entity.class && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                cur.getDeclaredMethod(name, params);
                return true;
            } catch (NoSuchMethodException ignored) {
                // Keep walking up to Entity.class.
            } catch (LinkageError | SecurityException ignored) {
                return true;
            }
        }
        return false;
    }

    private EntityCollisionIndex() {
    }

    /** Duck bridge on EntitySection exposing its copy-on-write entities, collidables, and O(1) item count. */
    public interface SectionBridge {
        default EntityAccess[] prts$allEntities() {
            return EMPTY;
        }

        EntityAccess[] prts$collidableEntities();

        int prts$itemEntityCount();
    }

    /** Duck bridge on EntitySectionStorage for zero-allocation hard-collision and item checks. */
    public interface StorageBridge {
        List<VoxelShape> prts$collectHardEntityCollisions(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable Collection<? extends Entity> partEntities);

        boolean prts$hasItemEntitiesInBox(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ);
    }

    /** Returns true if the entity's class may return true from {@code Entity#canBeCollidedWith()}. */
    public static boolean mayBeCollidedWith(@Nullable Object entity) {
        return entity != null && MAY_BE_COLLIDED_WITH.get(entity.getClass());
    }

    /** Returns true if the entity inherits vanilla {@code Entity#canCollideWith(Entity)} unchanged. */
    public static boolean usesDefaultCanCollideWith(@Nullable Entity entity) {
        return entity != null && USES_DEFAULT_CAN_COLLIDE_WITH.get(entity.getClass());
    }

    /** Appends an entity to a copy-on-write collidable array. */
    public static EntityAccess[] appendEntity(EntityAccess[] current, EntityAccess entity) {
        int len = current.length;
        if (len == 0) {
            return new EntityAccess[]{entity};
        }
        EntityAccess[] next = Arrays.copyOf(current, len + 1);
        next[len] = entity;
        return next;
    }

    /** Removes one occurrence of an entity from a copy-on-write collidable array. */
    public static EntityAccess[] removeEntity(EntityAccess[] current, EntityAccess entity) {
        int len = current.length;
        if (len == 0) {
            return EMPTY;
        }
        int idx = -1;
        for (int i = 0; i < len; i++) {
            if (current[i] == entity) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return current;
        }
        if (len == 1) {
            return EMPTY;
        }
        EntityAccess[] next = new EntityAccess[len - 1];
        if (idx > 0) {
            System.arraycopy(current, 0, next, 0, idx);
        }
        if (idx < len - 1) {
            System.arraycopy(current, idx + 1, next, idx, len - idx - 1);
        }
        return next;
    }

    /** Appends matching collision shapes from a section's collidable entity array. */
    @Nullable
    public static ImmutableList.Builder<VoxelShape> collectFromArray(
            EntityAccess[] candidates,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable ImmutableList.Builder<VoxelShape> builder) {
        for (int i = 0, n = candidates.length; i < n; i++) {
            EntityAccess access = candidates[i];
            if (!(access instanceof Entity candidate) || candidate == entity) {
                continue;
            }
            AABB cBox = candidate.getBoundingBox();
            if (!cBox.intersects(minX, minY, minZ, maxX, maxY, maxZ) || candidate.isSpectator()) {
                continue;
            }
            boolean collides = entity == null
                ? candidate.canBeCollidedWith()
                : entity.canCollideWith(candidate);
            if (collides) {
                if (builder == null) {
                    builder = ImmutableList.builder();
                }
                builder.add(Shapes.create(cBox));
            }
        }
        return builder;
    }

    /** Appends matching collision shapes from multipart entities such as dragon or modded boss parts. */
    @Nullable
    public static ImmutableList.Builder<VoxelShape> collectFromParts(
            @Nullable Collection<? extends Entity> partEntities,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable ImmutableList.Builder<VoxelShape> builder) {
        if (partEntities == null || partEntities.isEmpty()) {
            return builder;
        }
        for (Entity candidate : partEntities) {
            if (candidate == null || candidate == entity) {
                continue;
            }
            AABB cBox = candidate.getBoundingBox();
            if (!cBox.intersects(minX, minY, minZ, maxX, maxY, maxZ) || candidate.isSpectator()) {
                continue;
            }
            boolean collides = entity == null
                ? candidate.canBeCollidedWith()
                : entity.canCollideWith(candidate);
            if (collides) {
                if (builder == null) {
                    builder = ImmutableList.builder();
                }
                builder.add(Shapes.create(cBox));
            }
        }
        return builder;
    }

    /** Immutable-capacity append-only segment with volatile tail for lock-free zero-copy scans
     * across interleaved reads and tombstone removals. */
    public static final class Segment {
        public static final Segment EMPTY = new Segment(EntityCollisionIndex.EMPTY, 0);

        public final EntityAccess[] data;
        public volatile int tail;

        Segment(EntityAccess[] data, int tail) {
            this.data = data;
            this.tail = tail;
        }
    }

    /** Tombstone-compacted flat EntityAccess buffer with wait-free segment iteration, lazy dense
     * snapshot caching, and O(1) identity indexing above 32 elements so interleaved query+remove
     * loops (such as ItemEntity merges) avoid O(N^2) snapshot copy storms. */
    public static final class DenseEntityBuffer {
        private static final int INDEX_THRESHOLD = 32;
        private static final VarHandle SLOT_HANDLE =
            MethodHandles.arrayElementVarHandle(EntityAccess[].class);

        private volatile Segment current = Segment.EMPTY;
        private volatile int size;
        private volatile EntityAccess[] cachedSnapshot = EMPTY;
        private Reference2IntOpenHashMap<EntityAccess> indexByRef;
        private boolean hasDuplicates;

        public boolean isEmpty() {
            return this.size == 0;
        }

        public int size() {
            return this.size;
        }

        /** Wait-free handle to the current append-only segment; slots in [0, tail) may be null tombstones. */
        public Segment segment() {
            return this.current;
        }

        private void rebuildIndex(EntityAccess[] arr, int count) {
            this.hasDuplicates = false;
            if (count <= INDEX_THRESHOLD) {
                this.indexByRef = null;
                return;
            }
            Reference2IntOpenHashMap<EntityAccess> map = new Reference2IntOpenHashMap<>(count << 1);
            map.defaultReturnValue(-1);
            for (int i = 0; i < count; i++) {
                EntityAccess e = arr[i];
                if (e != null && map.put(e, i) >= 0) {
                    this.hasDuplicates = true;
                }
            }
            this.indexByRef = map;
        }

        private Segment compactLocked(Segment seg, int liveCount, int targetCap, @Nullable EntityAccess append) {
            EntityAccess[] oldArr = seg.data;
            int oldTail = seg.tail;
            EntityAccess[] nextArr = new EntityAccess[targetCap];
            int out = 0;
            for (int i = 0; i < oldTail; i++) {
                EntityAccess e = oldArr[i];
                if (e != null) {
                    nextArr[out++] = e;
                }
            }
            if (append != null) {
                nextArr[out++] = append;
            }
            Segment nextSeg = new Segment(nextArr, out);
            this.current = nextSeg;
            this.size = out;
            rebuildIndex(nextArr, out);
            return nextSeg;
        }

        public synchronized void add(EntityAccess entity) {
            if (entity == null) {
                return;
            }
            Segment seg = this.current;
            int pos = seg.tail;
            int nextSize = this.size + 1;
            if (pos < seg.data.length) {
                SLOT_HANDLE.setRelease(seg.data, pos, entity);
                seg.tail = pos + 1;
                this.size = nextSize;
                if (this.indexByRef != null) {
                    if (this.indexByRef.put(entity, pos) >= 0) {
                        this.hasDuplicates = true;
                    }
                } else if (nextSize > INDEX_THRESHOLD) {
                    rebuildIndex(seg.data, pos + 1);
                }
            } else {
                int targetCap = seg.data.length == 0 ? 4
                    : (nextSize <= (seg.data.length >>> 1)
                        ? Math.max(16, nextSize << 1)
                        : Math.max(4, seg.data.length << 1));
                compactLocked(seg, this.size, targetCap, entity);
            }
            this.cachedSnapshot = null;
        }

        public synchronized boolean remove(EntityAccess entity) {
            int n = this.size;
            if (n == 0 || entity == null) {
                return false;
            }
            Segment seg = this.current;
            EntityAccess[] arr = seg.data;
            int limit = seg.tail;
            int idx = -1;
            if (this.indexByRef != null) {
                int candidate = this.indexByRef.getInt(entity);
                if (candidate >= 0 && candidate < limit && arr[candidate] == entity) {
                    idx = candidate;
                } else if (!this.hasDuplicates) {
                    return false;
                }
            }
            if (idx < 0) {
                for (int i = 0; i < limit; i++) {
                    if (arr[i] == entity) {
                        idx = i;
                        break;
                    }
                }
            }
            if (idx < 0) {
                return false;
            }
            SLOT_HANDLE.setRelease(arr, idx, null);
            int nextSize = n - 1;
            this.size = nextSize;
            if (this.indexByRef != null && this.indexByRef.getInt(entity) == idx) {
                this.indexByRef.removeInt(entity);
            }
            if (nextSize == 0) {
                this.current = Segment.EMPTY;
                this.indexByRef = null;
                this.hasDuplicates = false;
                this.cachedSnapshot = EMPTY;
            } else {
                if (limit >= 64 && nextSize <= (limit >>> 1)) {
                    compactLocked(seg, nextSize, Math.max(16, nextSize << 1), null);
                }
                this.cachedSnapshot = null;
            }
            return true;
        }

        /** Wait-free read of the lazily published dense (null-free) immutable snapshot array. */
        public EntityAccess[] snapshot() {
            EntityAccess[] snap = this.cachedSnapshot;
            if (snap != null) {
                return snap;
            }
            synchronized (this) {
                snap = this.cachedSnapshot;
                if (snap == null) {
                    int n = this.size;
                    if (n == 0) {
                        snap = EMPTY;
                    } else {
                        Segment seg = this.current;
                        int limit = seg.tail;
                        EntityAccess[] arr = seg.data;
                        if (limit == n) {
                            snap = Arrays.copyOf(arr, n);
                        } else {
                            EntityAccess[] dense = new EntityAccess[n];
                            int out = 0;
                            for (int i = 0; i < limit && out < n; i++) {
                                EntityAccess e = arr[i];
                                if (e != null) {
                                    dense[out++] = e;
                                }
                            }
                            snap = out == n ? dense : Arrays.copyOf(dense, out);
                        }
                    }
                    this.cachedSnapshot = snap;
                }
                return snap;
            }
        }
    }

    /** Thread-safe swap-remove List backed by a lazily published immutable snapshot array so
     * ClassInstanceMultiMap stays CME-free across iterator/spliterator/stream reads without
     * CopyOnWriteArrayList O(N^2) copy amplification under dense entity clusters. */
    public static final class LazySnapshotList<T> extends AbstractList<T> implements RandomAccess {
        private static final int INDEX_THRESHOLD = 32;

        private Object[] data;
        private volatile int size;
        private volatile Object[] cachedSnapshot = EMPTY_OBJECTS;
        private Reference2IntOpenHashMap<Object> indexByRef;
        private boolean hasDuplicates;
        private boolean allIdentityEquals = true;

        public LazySnapshotList(int initialCapacity) {
            this.data = initialCapacity <= 0 ? EMPTY_OBJECTS : new Object[Math.max(4, initialCapacity)];
        }

        @Override
        public int size() {
            return this.size;
        }

        @Override
        public boolean isEmpty() {
            return this.size == 0;
        }

        @Override
        public synchronized boolean add(T element) {
            if (this.allIdentityEquals && element != null && !usesIdentityEquals(element)) {
                this.allIdentityEquals = false;
            }
            int n = this.size;
            if (n == this.data.length) {
                int nextCap = n == 0 ? 4 : (n << 1);
                this.data = Arrays.copyOf(this.data, nextCap);
            }
            this.data[n] = element;
            int nextSize = n + 1;
            this.size = nextSize;
            if (this.indexByRef != null) {
                if (this.indexByRef.put(element, n) >= 0) {
                    this.hasDuplicates = true;
                }
            } else if (nextSize > INDEX_THRESHOLD) {
                Reference2IntOpenHashMap<Object> map = new Reference2IntOpenHashMap<>(nextSize << 1);
                map.defaultReturnValue(-1);
                Object[] arr = this.data;
                for (int i = 0; i < nextSize; i++) {
                    if (map.put(arr[i], i) >= 0) {
                        this.hasDuplicates = true;
                    }
                }
                this.indexByRef = map;
            }
            this.cachedSnapshot = null;
            return true;
        }

        @Override
        public synchronized boolean remove(Object o) {
            int n = this.size;
            if (n == 0) {
                return false;
            }
            Object[] arr = this.data;
            int idx = -1;
            if (this.indexByRef != null) {
                int candidate = this.indexByRef.getInt(o);
                if (candidate >= 0 && candidate < n && arr[candidate] == o) {
                    idx = candidate;
                } else if (!this.hasDuplicates && this.allIdentityEquals && (o == null || usesIdentityEquals(o))) {
                    return false;
                }
            }
            if (idx < 0) {
                for (int i = 0; i < n; i++) {
                    if (arr[i] == o || (o != null && o.equals(arr[i]))) {
                        idx = i;
                        break;
                    }
                }
            }
            if (idx < 0) {
                return false;
            }
            int last = n - 1;
            Object removedObj = arr[idx];
            Object moved = arr[last];
            arr[idx] = moved;
            arr[last] = null;
            this.size = last;
            if (this.indexByRef != null) {
                if (this.indexByRef.getInt(removedObj) == idx) {
                    this.indexByRef.removeInt(removedObj);
                }
                if (idx != last) {
                    this.indexByRef.put(moved, idx);
                }
            }
            if (last == 0) {
                this.indexByRef = null;
                this.hasDuplicates = false;
                this.allIdentityEquals = true;
                this.data = EMPTY_OBJECTS;
                this.cachedSnapshot = EMPTY_OBJECTS;
            } else {
                if (arr.length >= 256 && last <= (arr.length >>> 3)) {
                    this.data = Arrays.copyOf(arr, Math.max(16, arr.length >>> 2));
                    if (last <= INDEX_THRESHOLD) {
                        this.indexByRef = null;
                        this.hasDuplicates = false;
                    } else if (this.indexByRef != null) {
                        this.indexByRef.trim(Math.max(64, last << 1));
                    }
                }
                this.cachedSnapshot = null;
            }
            return true;
        }

        @Override
        public boolean contains(Object o) {
            int n = this.size;
            if (n == 0) {
                return false;
            }
            if (n <= INDEX_THRESHOLD) {
                Object[] snap = snapshotArray();
                for (int i = 0; i < snap.length; i++) {
                    if (snap[i] == o || (o != null && o.equals(snap[i]))) {
                        return true;
                    }
                }
                return false;
            }
            synchronized (this) {
                int cur = this.size;
                if (cur == 0) {
                    return false;
                }
                if (this.indexByRef != null) {
                    if (this.indexByRef.containsKey(o)) {
                        return true;
                    }
                    if (!this.hasDuplicates && this.allIdentityEquals && (o == null || usesIdentityEquals(o))) {
                        return false;
                    }
                }
                Object[] arr = this.data;
                for (int i = 0; i < cur; i++) {
                    if (arr[i] == o || (o != null && o.equals(arr[i]))) {
                        return true;
                    }
                }
                return false;
            }
        }

        /** Wait-free read of the lazily published immutable snapshot array. */
        public Object[] snapshotArray() {
            Object[] snap = this.cachedSnapshot;
            if (snap != null) {
                return snap;
            }
            synchronized (this) {
                snap = this.cachedSnapshot;
                if (snap == null) {
                    int n = this.size;
                    snap = n == 0 ? EMPTY_OBJECTS : Arrays.copyOf(this.data, n);
                    this.cachedSnapshot = snap;
                }
                return snap;
            }
        }

        @SuppressWarnings("unchecked")
        public ImmutableList<T> immutableCopy() {
            Object[] snap = snapshotArray();
            if (snap.length == 0) {
                return ImmutableList.of();
            }
            return (ImmutableList<T>) ImmutableList.copyOf(snap);
        }

        @Override
        @SuppressWarnings("unchecked")
        public T get(int index) {
            Object[] snap = snapshotArray();
            return (T) snap[index];
        }

        @Override
        public Iterator<T> iterator() {
            Object[] snap = snapshotArray();
            if (snap.length == 0) {
                return Collections.emptyIterator();
            }
            return new ArrayListIterator<>(snap, 0);
        }

        @Override
        public ListIterator<T> listIterator() {
            return listIterator(0);
        }

        @Override
        public ListIterator<T> listIterator(int index) {
            Object[] snap = snapshotArray();
            if (index < 0 || index > snap.length) {
                throw new IndexOutOfBoundsException("Index: " + index + ", Size: " + snap.length);
            }
            return new ArrayListIterator<>(snap, index);
        }

        @Override
        public Spliterator<T> spliterator() {
            Object[] snap = snapshotArray();
            return Spliterators.spliterator(snap, Spliterator.ORDERED | Spliterator.IMMUTABLE);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void forEach(Consumer<? super T> action) {
            Objects.requireNonNull(action);
            Object[] snap = snapshotArray();
            for (int i = 0; i < snap.length; i++) {
                action.accept((T) snap[i]);
            }
        }

        @Override
        public Object[] toArray() {
            Object[] snap = snapshotArray();
            return snap.length == 0 ? EMPTY_OBJECTS : snap.clone();
        }

        @Override
        @SuppressWarnings("unchecked")
        public <E> E[] toArray(E[] a) {
            Object[] snap = snapshotArray();
            int len = snap.length;
            if (a.length < len) {
                return (E[]) Arrays.copyOf(snap, len, a.getClass());
            }
            System.arraycopy(snap, 0, a, 0, len);
            if (a.length > len) {
                a[len] = null;
            }
            return a;
        }

        private static final class ArrayListIterator<T> implements ListIterator<T> {
            private final Object[] snap;
            private int cursor;

            ArrayListIterator(Object[] snap, int cursor) {
                this.snap = snap;
                this.cursor = cursor;
            }

            @Override
            public boolean hasNext() {
                return this.cursor < this.snap.length;
            }

            @Override
            @SuppressWarnings("unchecked")
            public T next() {
                int i = this.cursor;
                if (i >= this.snap.length) {
                    throw new NoSuchElementException();
                }
                this.cursor = i + 1;
                return (T) this.snap[i];
            }

            @Override
            public boolean hasPrevious() {
                return this.cursor > 0;
            }

            @Override
            @SuppressWarnings("unchecked")
            public T previous() {
                int i = this.cursor - 1;
                if (i < 0) {
                    throw new NoSuchElementException();
                }
                this.cursor = i;
                return (T) this.snap[i];
            }

            @Override
            public int nextIndex() {
                return this.cursor;
            }

            @Override
            public int previousIndex() {
                return this.cursor - 1;
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void set(T t) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void add(T t) {
                throw new UnsupportedOperationException();
            }
        }
    }

    /** Thread-safe replacement for ServerLevel.dragonParts (Int2ObjectOpenHashMap) so concurrent
     * worker Level#getEntities scans never observe null slots or corrupted hash tables while
     * multipart entities enter or leave tracking. */
    public static final class ConcurrentPartEntityMap<E> extends AbstractInt2ObjectMap<E> {

        private final ConcurrentHashMap<Integer, E> map = new ConcurrentHashMap<>();
        private volatile ObjectList<E> valuesSnapshot = ObjectLists.emptyList();

        @Override
        public int size() {
            return this.valuesSnapshot.size();
        }

        @Override
        public boolean isEmpty() {
            return this.valuesSnapshot.isEmpty();
        }

        @Override
        public E get(int k) {
            return this.valuesSnapshot.isEmpty() ? null : this.map.get(k);
        }

        @Override
        public boolean containsKey(int k) {
            return !this.valuesSnapshot.isEmpty() && this.map.containsKey(k);
        }

        @Override
        public boolean containsValue(Object v) {
            return v != null && this.valuesSnapshot.contains(v);
        }

        @Override
        public ObjectCollection<E> values() {
            return this.valuesSnapshot;
        }

        @Override
        public IntSet keySet() {
            if (this.valuesSnapshot.isEmpty()) {
                return IntSets.EMPTY_SET;
            }
            IntArraySet keys = new IntArraySet(this.map.size());
            for (Integer k : this.map.keySet()) {
                if (k != null) {
                    keys.add(k.intValue());
                }
            }
            return IntSets.unmodifiable(keys);
        }

        @Override
        public ObjectSet<Int2ObjectMap.Entry<E>> int2ObjectEntrySet() {
            if (this.valuesSnapshot.isEmpty()) {
                return ObjectSets.emptySet();
            }
            ObjectArraySet<Int2ObjectMap.Entry<E>> entries = new ObjectArraySet<>(this.map.size());
            for (Map.Entry<Integer, E> e : this.map.entrySet()) {
                E val = e.getValue();
                if (val != null) {
                    entries.add(new BasicEntry<>(e.getKey(), val));
                }
            }
            return ObjectSets.unmodifiable(entries);
        }

        @Override
        public synchronized E put(int k, E v) {
            if (v == null) {
                return remove(k);
            }
            E prev = this.map.put(k, v);
            rebuildSnapshotLocked();
            return prev;
        }

        @Override
        public synchronized E remove(int k) {
            E prev = this.map.remove(k);
            if (prev != null) {
                rebuildSnapshotLocked();
            }
            return prev;
        }

        @Override
        @SuppressWarnings("unchecked")
        public synchronized void putAll(Map<? extends Integer, ? extends E> m) {
            if (m == null || m.isEmpty()) {
                return;
            }
            boolean changed = false;
            if (m instanceof Int2ObjectMap<?> fast) {
                for (Int2ObjectMap.Entry<?> e : fast.int2ObjectEntrySet()) {
                    E v = (E) e.getValue();
                    if (v != null) {
                        this.map.put(e.getIntKey(), v);
                        changed = true;
                    }
                }
            } else {
                for (Map.Entry<? extends Integer, ? extends E> e : m.entrySet()) {
                    Integer k = e.getKey();
                    E v = e.getValue();
                    if (k != null && v != null) {
                        this.map.put(k, v);
                        changed = true;
                    }
                }
            }
            if (changed) {
                rebuildSnapshotLocked();
            }
        }

        @Override
        public synchronized void clear() {
            if (!this.map.isEmpty()) {
                this.map.clear();
                this.valuesSnapshot = ObjectLists.emptyList();
            }
        }

        private void rebuildSnapshotLocked() {
            if (this.map.isEmpty()) {
                this.valuesSnapshot = ObjectLists.emptyList();
                return;
            }
            ObjectArrayList<E> list = new ObjectArrayList<>(this.map.size());
            for (E v : this.map.values()) {
                if (v != null) {
                    list.add(v);
                }
            }
            this.valuesSnapshot = list.isEmpty() ? ObjectLists.emptyList() : ObjectLists.unmodifiable(list);
        }
    }
}
