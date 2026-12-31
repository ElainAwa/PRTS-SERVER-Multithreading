package io.izzel.arclight.common.mixin.optimization.general;

import com.google.common.collect.ImmutableList;
import io.izzel.arclight.common.mod.compat.ModIds;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import net.minecraft.util.ClassInstanceMultiMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(ClassInstanceMultiMap.class)
@LoadIfMod(modid = {ModIds.LITHIUM, ModIds.CANARY, ModIds.RADIUM, ModIds.RECRUITS}, condition = LoadIfMod.ModCondition.ABSENT)
public class ClassInstanceMultiMapMixin<T> implements EntityCollisionIndex.ClassBucketBridge {

    // @formatter:off
    @Shadow @Final private Class<T> baseClass;
    @Shadow @Final @Mutable private Map<Class<?>, List<T>> byClass;
    @Shadow @Final @Mutable private List<T> allInstances;
    // @formatter:on

    private static final ArrayList<?> EMPTY_LIST = new ArrayList<>();

    // Lazy-snapshot swap-remove buckets keep entity queries lock-free and CME-free under parallel
    // workers without CopyOnWriteArrayList O(N^2) copy storms on dense item/entity clusters.
    @Unique
    private volatile ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> prts$byClass;
    @Unique
    private volatile ConcurrentHashMap<Class<?>, Collection<T>> prts$views;
    @Unique
    private volatile EntityCollisionIndex.LazySnapshotList<T> prts$all;
    @Unique
    private volatile Collection<T> prts$allView;
    @Unique
    private volatile EntityCollisionIndex.SubViewCache prts$lastSubCache;

    @Redirect(method = "<init>", at = @At(value = "INVOKE", remap = false, target = "Lcom/google/common/collect/Maps;newHashMap()Ljava/util/HashMap;"))
    private HashMap<Class<?>, List<T>> optimization$dropClass() {
        return null;
    }

    @SuppressWarnings("unchecked")
    @Redirect(method = "<init>", at = @At(value = "INVOKE", remap = false, target = "Lcom/google/common/collect/Lists;newArrayList()Ljava/util/ArrayList;"))
    private ArrayList<T> optimization$dropList() {
        return (ArrayList<T>) EMPTY_LIST;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", remap = false, target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object optimization$dropPut(Map<?, ?> map, Object key, Object value) {
        return null;
    }

    /** @author IzzelAliz @reason Concurrent-safe lazy map initialization with O(1) swap-remove buckets */
    @Overwrite(remap = false)
    public synchronized boolean add(T p_add_1_) {
        ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> map = this.prts$byClass;
        if (map != null) {
            boolean flag = false;
            for (Map.Entry<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> entry : map.entrySet()) {
                if (entry.getKey().isInstance(p_add_1_)) {
                    flag |= entry.getValue().add(p_add_1_);
                }
            }
            return flag;
        } else {
            EntityCollisionIndex.LazySnapshotList<T> all = new EntityCollisionIndex.LazySnapshotList<>(4);
            all.add(p_add_1_);
            Collection<T> allView = Collections.unmodifiableCollection(all);
            ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> created = new ConcurrentHashMap<>(4);
            ConcurrentHashMap<Class<?>, Collection<T>> views = new ConcurrentHashMap<>(4);
            created.put(baseClass, all);
            views.put(baseClass, allView);
            this.allInstances = all;
            this.byClass = (Map<Class<?>, List<T>>) (Map<?, ?>) created;
            this.prts$all = all;
            this.prts$allView = allView;
            this.prts$views = views;
            this.prts$byClass = created;
            return true;
        }
    }

    /** @author IzzelAliz @reason Concurrent-safe O(1) section removal matching lazy immutable snapshots */
    @Overwrite(remap = false)
    public synchronized boolean remove(Object p_remove_1_) {
        ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> map = this.prts$byClass;
        if (map == null) return false;
        boolean flag = false;
        for (Map.Entry<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> entry : map.entrySet()) {
            if (entry.getKey().isInstance(p_remove_1_)) {
                flag |= entry.getValue().remove(p_remove_1_);
            }
        }
        return flag;
    }

    /** @author IzzelAliz @reason Concurrent containment check against lazy-indexed buckets */
    @Overwrite(remap = false)
    public boolean contains(Object p_contains_1_) {
        if (p_contains_1_ == null) {
            return false;
        }
        ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> map = this.prts$byClass;
        if (map == null) {
            return false;
        }
        EntityCollisionIndex.LazySnapshotList<T> bucket = map.get(p_contains_1_.getClass());
        if (bucket != null) {
            return bucket.contains(p_contains_1_);
        }
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        return all != null && all.contains(p_contains_1_);
    }

    /** @author IzzelAliz @reason Lock-free snapshot view for concurrent section entity queries */
    @Overwrite
    @SuppressWarnings("unchecked")
    public <S> Collection<S> find(Class<S> p_219790_1_) {
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        if (p_219790_1_ == baseClass) {
            return (Collection<S>) this.prts$allView;
        }
        EntityCollisionIndex.SubViewCache cached = this.prts$lastSubCache;
        if (cached != null && cached.type() == p_219790_1_) {
            return (Collection<S>) cached.view();
        }
        ConcurrentHashMap<Class<?>, Collection<T>> views = this.prts$views;
        if (views == null) {
            return Collections.emptyList();
        }
        Collection<T> view = views.get(p_219790_1_);
        if (view == null) {
            EntityCollisionIndex.LazySnapshotList<T> created = this.prts$createList(p_219790_1_);
            view = views.get(p_219790_1_);
            if (view == null) {
                view = Collections.unmodifiableCollection(created);
            }
        }
        this.prts$lastSubCache = new EntityCollisionIndex.SubViewCache(p_219790_1_, view);
        return (Collection<S>) view;
    }

    @Override
    public Object[] prts$findBucketSnapshot(Class<?> clazz) {
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        if (all == null || all.isEmpty()) {
            return EntityCollisionIndex.EMPTY_OBJECTS;
        }
        if (clazz == this.baseClass) {
            return all.snapshotArray();
        }
        if (!this.baseClass.isAssignableFrom(clazz)) {
            return null;
        }
        ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> map = this.prts$byClass;
        if (map == null) {
            return EntityCollisionIndex.EMPTY_OBJECTS;
        }
        EntityCollisionIndex.LazySnapshotList<T> bucket = map.get(clazz);
        if (bucket == null) {
            bucket = this.prts$createList(clazz);
        }
        return bucket.snapshotArray();
    }

    /** @author IzzelAliz @reason Iterate over lazily published immutable snapshot without CME */
    @Overwrite(remap = false)
    public Iterator<T> iterator() {
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        return all == null || all.isEmpty() ? Collections.emptyIterator() : all.iterator();
    }

    /** @author IzzelAliz @reason Return immutable copy from lazy snapshot array */
    @Overwrite
    public List<T> getAllInstances() {
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        return all == null ? ImmutableList.of() : all.immutableCopy();
    }

    /** @author IzzelAliz @reason Read size from volatile dense bucket size */
    @Overwrite(remap = false)
    public int size() {
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        return all == null ? 0 : all.size();
    }

    @Unique
    @SuppressWarnings("unchecked")
    private synchronized <S> EntityCollisionIndex.LazySnapshotList<T> prts$createList(Class<S> p_219790_1_) {
        if (!this.baseClass.isAssignableFrom(p_219790_1_)) {
            throw new IllegalArgumentException("Don't know how to search for " + p_219790_1_);
        }
        ConcurrentHashMap<Class<?>, EntityCollisionIndex.LazySnapshotList<T>> map = this.prts$byClass;
        if (map == null) {
            return new EntityCollisionIndex.LazySnapshotList<>(0);
        }
        EntityCollisionIndex.LazySnapshotList<T> existing = map.get(p_219790_1_);
        if (existing != null) {
            return existing;
        }
        EntityCollisionIndex.LazySnapshotList<T> all = this.prts$all;
        EntityCollisionIndex.LazySnapshotList<T> list = new EntityCollisionIndex.LazySnapshotList<>(4);
        if (all != null) {
            Object[] snap = all.snapshotArray();
            for (int i = 0; i < snap.length; i++) {
                Object value = snap[i];
                if (p_219790_1_.isInstance(value)) {
                    list.add((T) value);
                }
            }
        }
        ConcurrentHashMap<Class<?>, Collection<T>> views = this.prts$views;
        if (views != null) {
            views.put(p_219790_1_, Collections.unmodifiableCollection(list));
        }
        map.put(p_219790_1_, list);
        return list;
    }
}
