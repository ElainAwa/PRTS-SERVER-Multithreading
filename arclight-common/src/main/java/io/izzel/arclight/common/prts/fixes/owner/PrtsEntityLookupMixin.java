/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentInt2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.util.AbortableIterationConsumer;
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
 * so high-frequency reads never contend with concurrent worker entity removals. */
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
    private final ConcurrentInt2ObjectMap<T> prts$byId = new ConcurrentInt2ObjectMap<>();

    @Unique
    private final ConcurrentHashMap<UUID, T> prts$byUuid = new ConcurrentHashMap<>();

    @Unique
    private final ArrayList<T> prts$denseList = new ArrayList<>(1024);

    @Unique
    private final Int2IntOpenHashMap prts$denseIndex = new Int2IntOpenHashMap(1024);

    @Unique
    private volatile List<T> prts$cachedAll;

    /** @author PRTS @reason Snapshot values under lock before invoking caller consumer. */
    @Overwrite
    public <U extends T> void getEntities(EntityTypeTest<T, U> filter,
                                          AbortableIterationConsumer<U> consumer) {
        List<T> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(this.byId.values());
        }
        for (T entity : snapshot) {
            U matched = filter.tryCast(entity);
            if (matched != null && consumer.accept(matched).shouldAbort()) {
                return;
            }
        }
    }

    /** @author PRTS @reason Return a cached immutable snapshot invalidated on add/remove so
     * NaturalSpawner and callers never race removals or copy all entities every tick. */
    @Overwrite
    public Iterable<T> getAllEntities() {
        List<T> cached = this.prts$cachedAll;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            cached = this.prts$cachedAll;
            if (cached == null) {
                @SuppressWarnings("unchecked")
                T[] arr = (T[]) this.prts$denseList.toArray(new EntityAccess[0]);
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
        if (existingIdx >= 0) {
            this.prts$denseList.set(existingIdx, entity);
        } else {
            this.prts$denseIndex.put(id, this.prts$denseList.size());
            this.prts$denseList.add(entity);
        }
        this.prts$cachedAll = null;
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
