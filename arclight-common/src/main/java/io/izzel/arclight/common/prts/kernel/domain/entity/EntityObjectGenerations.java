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
    private static final int CAP = 1 << 16;
    private static final int FAST_SLOTS = 1 << 16;
    private static final int FAST_MASK = FAST_SLOTS - 1;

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
        final AtomicReferenceArray<IdSlot> byEntityId = new AtomicReferenceArray<>(FAST_SLOTS);

        WorldTable(String worldId, long epoch) {
            this.worldId = worldId;
            this.epoch = epoch;
        }

        IdSlot getByEntityId(int entityId) {
            return entityId >= 0 ? byEntityId.get(entityId & FAST_MASK) : null;
        }

        void bindEntityId(int entityId, IdSlot slot) {
            if (entityId >= 0) {
                byEntityId.set(entityId & FAST_MASK, slot);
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
            evictOne(table, uuid);
        }
        return slot;
    }

    private void evictOne(WorldTable preferred, UUID justInserted) {
        WorldTable victim = preferred;
        if (preferred.entries.size() <= 1) {
            int largest = 0;
            for (WorldTable table : worlds.values()) {
                if (table != preferred && table.entries.size() > largest) {
                    largest = table.entries.size();
                    victim = table;
                }
            }
        }
        if (tryEvictFrom(victim, justInserted)) {
            return;
        }
        for (WorldTable table : worlds.values()) {
            if (table != victim && tryEvictFrom(table, justInserted)) {
                return;
            }
        }
    }

    private boolean tryEvictFrom(WorldTable table, UUID keep) {
        UUID oldest = table.fifo.poll();
        if (oldest == null) {
            return false;
        }
        if (oldest.equals(keep)) {
            table.fifo.add(oldest);
            return false;
        }
        IdSlot removed = table.entries.remove(oldest);
        if (removed != null) {
            removed.evicted = true;
            totalSize.decrementAndGet();
            return true;
        }
        return false;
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

    /** Current total tracked entity generation entries across all worlds. */
    public int trackedEntryCount() {
        return totalSize.get();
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
