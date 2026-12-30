/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Synchronises EntityLookup mutations and mirrors ID/UUID lookups into lock-free concurrent tables
 * while caching immutable whole-world and per-EntityType snapshots for wait-free selector scans. */
@Mixin(EntityLookup.class)
public abstract class PrtsEntityLookupMixin<T extends EntityAccess> {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private Int2ObjectMap<T> byId;

    @Shadow
    @Final
    private Map<UUID, T> byUuid;

    @Unique
    private static final EntityAccess[] PRTS_EMPTY_ARRAY = new EntityAccess[0];

    @Unique
    private final ConcurrentInt2ObjectMap<T> prts$byId = new ConcurrentInt2ObjectMap<>();

    @Unique
    private final ConcurrentHashMap<UUID, T> prts$byUuid = new ConcurrentHashMap<>();

    @Unique
    private final ArrayList<T> prts$denseList = new ArrayList<>(1024);

    @Unique
    private final Int2IntOpenHashMap prts$denseIndex = new Int2IntOpenHashMap(1024);

    @Unique
    private volatile List<T> prts$cachedAll;

    @Unique
    private volatile EntityAccess[] prts$cachedArray;

    @Unique
    private volatile ConcurrentHashMap<EntityType<?>, Object[]> prts$byTypeCache;

    @Unique
    private volatile long prts$mutationEpoch;

    /** @author PRTS @reason Reuse cached immutable snapshots and lazy per-EntityType indexes to avoid
     * copying the entire entity table on every command selector or entity lookup call. */
    @SuppressWarnings("unchecked")
    @Overwrite
    public <U extends T> void getEntities(EntityTypeTest<T, U> filter,
                                          AbortableIterationConsumer<U> consumer) {
        Object[] snapshot = (filter instanceof EntityType<?> entityType)
            ? prts$getCachedByType(entityType)
            : prts$getCachedArray();
        for (int i = 0, n = snapshot.length; i < n; i++) {
            U matched = filter.tryCast((T) snapshot[i]);
            if (matched != null && consumer.accept(matched).shouldAbort()) {
                return;
            }
        }
    }

    @Unique
    private EntityAccess[] prts$getCachedArray() {
        EntityAccess[] cached = this.prts$cachedArray;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = this.prts$cachedArray;
            if (cached == null) {
                cached = this.prts$denseList.isEmpty()
                    ? PRTS_EMPTY_ARRAY
                    : this.prts$denseList.toArray(new EntityAccess[0]);
                this.prts$cachedArray = cached;
            }
            return cached;
        }
    }

    @Unique
    private Object[] prts$getCachedByType(EntityType<?> entityType) {
        ConcurrentHashMap<EntityType<?>, Object[]> cache = this.prts$byTypeCache;
        if (cache == null) {
            synchronized (this) {
                cache = this.prts$byTypeCache;
                if (cache == null) {
                    cache = new ConcurrentHashMap<>(32);
                    this.prts$byTypeCache = cache;
                }
            }
        }
        Object[] hit = cache.get(entityType);
        if (hit != null) {
            return hit;
        }
        long epoch = this.prts$mutationEpoch;
        EntityAccess[] all = prts$getCachedArray();
        ArrayList<Object> matches = null;
        for (int i = 0, n = all.length; i < n; i++) {
            Object obj = all[i];
            if (obj instanceof Entity e && e.getType() == entityType) {
                if (matches == null) {
                    matches = new ArrayList<>(16);
                }
                matches.add(obj);
            }
        }
        Object[] result = matches == null ? PRTS_EMPTY_ARRAY : matches.toArray();
        synchronized (this) {
            if (this.prts$mutationEpoch == epoch) {
                cache.put(entityType, result);
            }
        }
        return result;
    }

    /** @author PRTS @reason Return a cached immutable snapshot invalidated on add/remove so
     * NaturalSpawner and callers never race removals or copy all entities every tick. */
    @SuppressWarnings("unchecked")
    @Overwrite
    public Iterable<T> getAllEntities() {
        List<T> cached = this.prts$cachedAll;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = this.prts$cachedAll;
            if (cached == null) {
                T[] arr = (T[]) prts$getCachedArray();
                cached = java.util.Collections.unmodifiableList(java.util.Arrays.asList(arr));
                this.prts$cachedAll = cached;
            }
            return cached;
        }
    }

    /** @author PRTS @reason Synchronise entity registration across shadowed maps and lock-free lookup mirrors. */
    @Overwrite
    public synchronized void add(T entity) {
        UUID uuid = entity.getUUID();
        if (this.byUuid.containsKey(uuid)) {
            LOGGER.warn("Duplicate entity UUID {}: {}", uuid, entity);
            return;
        }
        int id = entity.getId();
        this.byUuid.put(uuid, entity);
        this.byId.put(id, entity);
        this.prts$byUuid.put(uuid, entity);
        this.prts$byId.put(id, entity);
        int existingIdx = this.prts$denseIndex.getOrDefault(id, -1);
        T previous = null;
        if (existingIdx >= 0) {
            previous = this.prts$denseList.set(existingIdx, entity);
        } else {
            this.prts$denseIndex.put(id, this.prts$denseList.size());
            this.prts$denseList.add(entity);
        }
        // Clear array snapshots BEFORE advancing mutationEpoch so a concurrent reader that observes
        // the new epoch cannot read a pre-mutation prts$cachedArray and cache a stale per-type result.
        this.prts$cachedAll = null;
        this.prts$cachedArray = null;
        this.prts$mutationEpoch++;
        ConcurrentHashMap<EntityType<?>, Object[]> typeCache = this.prts$byTypeCache;
        if (typeCache != null) {
            if (previous instanceof Entity pe) {
                typeCache.remove(pe.getType());
            }
            if (entity instanceof Entity e) {
                typeCache.remove(e.getType());
            }
        }
    }

    /** @author PRTS @reason Synchronise entity removal across shadowed maps and lock-free lookup mirrors. */
    @Overwrite
    public synchronized void remove(T entity) {
        UUID uuid = entity.getUUID();
        int id = entity.getId();
        this.byUuid.remove(uuid);
        this.byId.remove(id);
        this.prts$byUuid.remove(uuid);
        this.prts$byId.remove(id);
        if (this.prts$denseIndex.containsKey(id)) {
            int idx = this.prts$denseIndex.remove(id);
            int lastIdx = this.prts$denseList.size() - 1;
            T last = this.prts$denseList.remove(lastIdx);
            if (idx < lastIdx) {
                this.prts$denseList.set(idx, last);
                this.prts$denseIndex.put(last.getId(), idx);
            }
        }
        this.prts$cachedAll = null;
        this.prts$cachedArray = null;
        this.prts$mutationEpoch++;
        ConcurrentHashMap<EntityType<?>, Object[]> typeCache = this.prts$byTypeCache;
        if (typeCache != null && entity instanceof Entity e) {
            typeCache.remove(e.getType());
        }
    }

    /** @author PRTS @reason Wait-free lookup by numeric entity ID via paged mirror table. */
    @Overwrite
    @Nullable
    public T getEntity(int id) {
        return this.prts$byId.get(id);
    }

    /** @author PRTS @reason Lock-free lookup by UUID via concurrent mirror table. */
    @Overwrite
    @Nullable
    public T getEntity(UUID uuid) {
        return uuid == null ? null : this.prts$byUuid.get(uuid);
    }

    /** @author PRTS @reason Lock-free entity count query. */
    @Overwrite
    public int count() {
        return this.prts$byUuid.size();
    }
}
