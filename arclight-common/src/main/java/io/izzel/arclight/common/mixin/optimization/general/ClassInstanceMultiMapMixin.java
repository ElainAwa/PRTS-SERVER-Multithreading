package io.izzel.arclight.common.mixin.optimization.general;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterators;
import io.izzel.arclight.common.mod.compat.ModIds;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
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
import java.util.concurrent.CopyOnWriteArrayList;

@Mixin(ClassInstanceMultiMap.class)
@LoadIfMod(modid = {ModIds.LITHIUM, ModIds.CANARY, ModIds.RADIUM, ModIds.RECRUITS}, condition = LoadIfMod.ModCondition.ABSENT)
public class ClassInstanceMultiMapMixin<T> {

    // @formatter:off
    @Shadow @Final private Class<T> baseClass;
    @Shadow @Final @Mutable private Map<Class<?>, List<T>> byClass;
    @Shadow @Final @Mutable private List<T> allInstances;
    // @formatter:on

    private static final ArrayList<?> EMPTY_LIST = new ArrayList<>();

    // Copy-on-write section backing keeps entity queries lock-free and immune to
    // ConcurrentModificationException when parallel entity workers move across sections.
    @Unique
    private volatile ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<T>> prts$byClass;
    @Unique
    private volatile ConcurrentHashMap<Class<?>, Collection<T>> prts$views;
    @Unique
    private volatile CopyOnWriteArrayList<T> prts$all;
    @Unique
    private volatile Collection<T> prts$allView;
    @Unique
    private volatile Class<?> prts$lastSubClass;
    @Unique
    private volatile Collection<?> prts$lastSubView;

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

    /** @author IzzelAliz @reason Concurrent-safe lazy map initialization for entity section storage */
    @Overwrite(remap = false)
    public synchronized boolean add(T p_add_1_) {
        ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<T>> map = this.prts$byClass;
        if (map != null) {
            boolean flag = false;
            for (Map.Entry<Class<?>, CopyOnWriteArrayList<T>> entry : map.entrySet()) {
                if (entry.getKey().isInstance(p_add_1_)) {
                    flag |= entry.getValue().add(p_add_1_);
                }
            }
            return flag;
        } else {
            CopyOnWriteArrayList<T> all = new CopyOnWriteArrayList<>();
            all.add(p_add_1_);
            Collection<T> allView = Collections.unmodifiableCollection(all);
            ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<T>> created = new ConcurrentHashMap<>(4);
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

    /** @author IzzelAliz @reason Concurrent-safe section removal matching copy-on-write snapshots */
    @Overwrite(remap = false)
    public synchronized boolean remove(Object p_remove_1_) {
        ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<T>> map = this.prts$byClass;
        if (map == null) return false;
        boolean flag = false;
        for (Map.Entry<Class<?>, CopyOnWriteArrayList<T>> entry : map.entrySet()) {
            if (entry.getKey().isInstance(p_remove_1_)) {
                flag |= entry.getValue().remove(p_remove_1_);
            }
        }
        return flag;
    }

    /** @author IzzelAliz @reason Lock-free containment check against copy-on-write snapshots */
    @Overwrite(remap = false)
    public boolean contains(Object p_contains_1_) {
        return this.prts$byClass != null && this.find(p_contains_1_.getClass()).contains(p_contains_1_);
    }

    /** @author IzzelAliz @reason Lock-free snapshot view for concurrent section entity queries */
    @Overwrite
    @SuppressWarnings("unchecked")
    public <S> Collection<S> find(Class<S> p_219790_1_) {
        CopyOnWriteArrayList<T> all = this.prts$all;
        if (all == null || all.isEmpty()) {
            return Collections.emptyList();
        }
        if (p_219790_1_ == baseClass) {
            return (Collection<S>) this.prts$allView;
        }
        if (p_219790_1_ == this.prts$lastSubClass) {
            Collection<?> cached = this.prts$lastSubView;
            if (cached != null) {
                return (Collection<S>) cached;
            }
        }
        ConcurrentHashMap<Class<?>, Collection<T>> views = this.prts$views;
        if (views == null) {
            return Collections.emptyList();
        }
        Collection<T> view = views.get(p_219790_1_);
        if (view == null) {
            CopyOnWriteArrayList<T> created = this.prts$createList(p_219790_1_);
            view = views.get(p_219790_1_);
            if (view == null) {
                view = Collections.unmodifiableCollection(created);
            }
        }
        this.prts$lastSubView = view;
        this.prts$lastSubClass = p_219790_1_;
        return (Collection<S>) view;
    }

    /** @author IzzelAliz @reason Iterate over copy-on-write snapshot without concurrent modification */
    @Overwrite(remap = false)
    public Iterator<T> iterator() {
        CopyOnWriteArrayList<T> all = this.prts$all;
        return all == null || all.isEmpty() ? Collections.emptyIterator()
            : Iterators.unmodifiableIterator(all.iterator());
    }

    /** @author IzzelAliz @reason Return immutable copy from volatile copy-on-write snapshot */
    @Overwrite
    public List<T> getAllInstances() {
        CopyOnWriteArrayList<T> all = this.prts$all;
        return all == null ? ImmutableList.of() : ImmutableList.copyOf(all);
    }

    /** @author IzzelAliz @reason Read size from volatile copy-on-write snapshot */
    @Overwrite(remap = false)
    public int size() {
        CopyOnWriteArrayList<T> all = this.prts$all;
        return all == null ? 0 : all.size();
    }

    @Unique
    private synchronized <S> CopyOnWriteArrayList<T> prts$createList(Class<S> p_219790_1_) {
        if (!this.baseClass.isAssignableFrom(p_219790_1_)) {
            throw new IllegalArgumentException("Don't know how to search for " + p_219790_1_);
        }
        ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<T>> map = this.prts$byClass;
        if (map == null) {
            return new CopyOnWriteArrayList<>();
        }
        CopyOnWriteArrayList<T> existing = map.get(p_219790_1_);
        if (existing != null) {
            return existing;
        }
        CopyOnWriteArrayList<T> all = this.prts$all;
        List<T> matched = new ArrayList<>();
        if (all != null) {
            for (T value : all) {
                if (p_219790_1_.isInstance(value)) {
                    matched.add(value);
                }
            }
        }
        CopyOnWriteArrayList<T> list = new CopyOnWriteArrayList<>(matched);
        ConcurrentHashMap<Class<?>, Collection<T>> views = this.prts$views;
        if (views != null) {
            views.put(p_219790_1_, Collections.unmodifiableCollection(list));
        }
        map.put(p_219790_1_, list);
        return list;
    }
}
