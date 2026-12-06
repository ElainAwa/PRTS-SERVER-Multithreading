/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity;

import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * The object lifecycle generations the entity domain has seen: one monotone number per UUID pair in
 * one world. A number is minted when the pair is first observed and the whole world's numbers are
 * retired when the world incarnation moves, so a row frozen against one object can never match a
 * later object that reuses its numeric id. Thread-safe for concurrent worker lookups and caches the
 * canonical entity-state node key per observed generation so hot paths avoid per-tick formatting.
 */
public final class EntityObjectGenerations {

    /** Memory guard of the seen-pair table: past it the oldest pair is forgotten, which only makes
     * a later write-back refuse. */
    private static final int CAP = 1 << 20;
    private static final int PAGE_SHIFT = 10;
    private static final int PAGE_SIZE = 1 << PAGE_SHIFT;
    private static final int PAGE_MASK = PAGE_SIZE - 1;
    private static final int MAX_PAGES = 1024;
    private static final int FAST_LIMIT = MAX_PAGES << PAGE_SHIFT;

    private static final EntityObjectGenerations SHARED = new EntityObjectGenerations();

    /** Cached lifecycle generation, canonical entity-state key, and OBJECT ownership domain. */
    public record Entry(long generation, String entityStateKey, OwnershipDomain actorDomain) {
    }

    private static final class IdSlot {
        final long uuidHigh;
        final long uuidLow;
        final Entry entry;
        volatile boolean evicted;

        IdSlot(long uuidHigh, long uuidLow, Entry entry) {
            this.uuidHigh = uuidHigh;
            this.uuidLow = uuidLow;
            this.entry = entry;
        }
    }

    private static final class WorldTable {
        final String worldId;
        volatile long epoch;
        final ConcurrentHashMap<UUID, IdSlot> entries = new ConcurrentHashMap<>();
        final ConcurrentLinkedQueue<UUID> fifo = new ConcurrentLinkedQueue<>();
        final AtomicReferenceArray<AtomicReferenceArray<IdSlot>> byEntityId =
            new AtomicReferenceArray<>(MAX_PAGES);

        WorldTable(String worldId, long epoch) {
            this.worldId = worldId;
            this.epoch = epoch;
        }

        IdSlot getByEntityId(int entityId) {
            if (entityId >= 0 && entityId < FAST_LIMIT) {
                AtomicReferenceArray<IdSlot> page = byEntityId.get(entityId >>> PAGE_SHIFT);
                return page == null ? null : page.get(entityId & PAGE_MASK);
            }
            return null;
        }

        void bindEntityId(int entityId, IdSlot slot) {
            if (entityId >= 0 && entityId < FAST_LIMIT) {
                int pageIdx = entityId >>> PAGE_SHIFT;
                AtomicReferenceArray<IdSlot> page = byEntityId.get(pageIdx);
                if (page == null) {
                    AtomicReferenceArray<IdSlot> created = new AtomicReferenceArray<>(PAGE_SIZE);
                    page = byEntityId.compareAndSet(pageIdx, null, created)
                        ? created : byEntityId.get(pageIdx);
                }
                page.set(entityId & PAGE_MASK, slot);
            }
        }
    }

    private final ConcurrentHashMap<String, WorldTable> worlds = new ConcurrentHashMap<>();
    private volatile WorldTable lastWorld;
    private final AtomicLong nextGeneration = new AtomicLong(1L);
    private final AtomicInteger totalSize = new AtomicInteger();

    private EntityObjectGenerations() {
    }

    /** The table the entity domain observes its rows into. */
    public static EntityObjectGenerations shared() {
        return SHARED;
    }

    /** Observes one live pair and answers its lifecycle generation. */
    public long observe(String worldId, long worldEpoch, long uuidHigh, long uuidLow) {
        if (worldId == null || worldId.isEmpty()) {
            return 0L;
        }
        return observeEntry(worldId, worldEpoch, new UUID(uuidHigh, uuidLow)).generation();
    }

    /** Observes one live UUID and answers its cached generation and entity-state key. */
    public Entry observeEntry(String worldId, long worldEpoch, UUID uuid) {
        if (worldId == null || worldId.isEmpty() || uuid == null) {
            return null;
        }
        WorldTable table = resolveOrResetWorld(worldId, worldEpoch);
        IdSlot existing = table.entries.get(uuid);
        if (existing != null) {
            return existing.entry;
        }
        return mint(table, uuid).entry;
    }

    /** Observes one live entity using a wait-free entity-id fast cache validated against UUID. */
    public Entry observeEntry(String worldId, long worldEpoch, int entityId, UUID uuid) {
        if (worldId == null || worldId.isEmpty() || uuid == null) {
            return null;
        }
        WorldTable table = resolveOrResetWorld(worldId, worldEpoch);
        long hi = uuid.getMostSignificantBits();
        long lo = uuid.getLeastSignificantBits();
        IdSlot cached = table.getByEntityId(entityId);
        if (cached != null && !cached.evicted && cached.uuidHigh == hi && cached.uuidLow == lo) {
            return cached.entry;
        }
        IdSlot slot = table.entries.get(uuid);
        if (slot == null) {
            slot = mint(table, uuid);
        }
        table.bindEntityId(entityId, slot);
        return slot.entry;
    }

    private WorldTable resolveOrResetWorld(String worldId, long worldEpoch) {
        WorldTable table = lastWorld;
        if (table == null || !worldId.equals(table.worldId)) {
            table = worlds.get(worldId);
        }
        if (table == null || table.epoch != worldEpoch) {
            table = resetOrCreateWorld(worldId, worldEpoch);
        }
        return table;
    }

    private synchronized WorldTable resetOrCreateWorld(String worldId, long worldEpoch) {
        WorldTable current = worlds.get(worldId);
        if (current != null && current.epoch == worldEpoch) {
            lastWorld = current;
            return current;
        }
        if (current != null) {
            totalSize.addAndGet(-current.entries.size());
        }
        WorldTable fresh = new WorldTable(worldId, worldEpoch);
        worlds.put(worldId, fresh);
        lastWorld = fresh;
        return fresh;
    }

    private synchronized IdSlot mint(WorldTable table, UUID uuid) {
        IdSlot existing = table.entries.get(uuid);
        if (existing != null) {
            return existing;
        }
        long minted = nextGeneration.getAndIncrement();
        long hi = uuid.getMostSignificantBits();
        long lo = uuid.getLeastSignificantBits();
        String key = FrozenDeclarations.ENTITY_STATE_PREFIX + hi + ":" + lo + ":" + minted;
        Entry entry = new Entry(minted, key,
            new OwnershipDomain(table.worldId, WriteLevel.OBJECT, key));
        IdSlot slot = new IdSlot(hi, lo, entry);
        table.entries.put(uuid, slot);
        table.fifo.add(uuid);
        if (totalSize.incrementAndGet() > CAP) {
            evictOne(table);
        }
        return slot;
    }

    private void evictOne(WorldTable preferred) {
        UUID oldest = preferred.fifo.poll();
        if (oldest != null) {
            IdSlot removed = preferred.entries.remove(oldest);
            if (removed != null) {
                removed.evicted = true;
                totalSize.decrementAndGet();
                return;
            }
        }
        for (WorldTable table : worlds.values()) {
            UUID candidate = table.fifo.poll();
            if (candidate != null) {
                IdSlot removed = table.entries.remove(candidate);
                if (removed != null) {
                    removed.evicted = true;
                    totalSize.decrementAndGet();
                    return;
                }
            }
        }
    }

    /** The lifecycle generation of one pair in one world, or zero when it was never observed. */
    public long generationOf(String worldId, long uuidHigh, long uuidLow) {
        if (worldId == null) {
            return 0L;
        }
        return generationOf(worldId, new UUID(uuidHigh, uuidLow));
    }

    /** Zero-allocation lookup of the lifecycle generation using an existing UUID reference. */
    public long generationOf(String worldId, UUID uuid) {
        Entry entry = entryOf(worldId, uuid);
        return entry == null ? 0L : entry.generation();
    }

    /** Zero-allocation lookup of both lifecycle generation and cached entity-state key. */
    public Entry entryOf(String worldId, UUID uuid) {
        if (worldId == null || uuid == null) {
            return null;
        }
        WorldTable table = resolveWorld(worldId);
        if (table == null) {
            return null;
        }
        IdSlot slot = table.entries.get(uuid);
        return slot == null ? null : slot.entry;
    }

    /** Wait-free entity-id cached lookup validated against the live UUID and eviction state. */
    public Entry entryForEntity(String worldId, int entityId, UUID uuid) {
        if (worldId == null || uuid == null) {
            return null;
        }
        WorldTable table = resolveWorld(worldId);
        if (table == null) {
            return null;
        }
        long hi = uuid.getMostSignificantBits();
        long lo = uuid.getLeastSignificantBits();
        IdSlot cached = table.getByEntityId(entityId);
        if (cached != null && !cached.evicted && cached.uuidHigh == hi && cached.uuidLow == lo) {
            return cached.entry;
        }
        IdSlot slot = table.entries.get(uuid);
        if (slot != null) {
            table.bindEntityId(entityId, slot);
            return slot.entry;
        }
        return null;
    }

    private WorldTable resolveWorld(String worldId) {
        WorldTable table = lastWorld;
        if (table == null || !worldId.equals(table.worldId)) {
            table = worlds.get(worldId);
            if (table != null) {
                lastWorld = table;
            }
        }
        return table;
    }
}
