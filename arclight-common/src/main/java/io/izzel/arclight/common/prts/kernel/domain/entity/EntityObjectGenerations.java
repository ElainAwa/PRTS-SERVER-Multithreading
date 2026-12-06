/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity;

import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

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

    private static final EntityObjectGenerations SHARED = new EntityObjectGenerations();

    /** Cached lifecycle generation and its canonical entity-state domain key. */
    public record Entry(long generation, String entityStateKey) {
    }

    private static final class WorldTable {
        volatile long epoch;
        final ConcurrentHashMap<UUID, Entry> entries = new ConcurrentHashMap<>();
        final ConcurrentLinkedQueue<UUID> fifo = new ConcurrentLinkedQueue<>();

        WorldTable(long epoch) {
            this.epoch = epoch;
        }
    }

    private final ConcurrentHashMap<String, WorldTable> worlds = new ConcurrentHashMap<>();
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
        WorldTable table = worlds.get(worldId);
        if (table == null || table.epoch != worldEpoch) {
            table = resetOrCreateWorld(worldId, worldEpoch);
        }
        Entry existing = table.entries.get(uuid);
        if (existing != null) {
            return existing;
        }
        return mint(table, uuid);
    }

    private synchronized WorldTable resetOrCreateWorld(String worldId, long worldEpoch) {
        WorldTable current = worlds.get(worldId);
        if (current != null && current.epoch == worldEpoch) {
            return current;
        }
        if (current != null) {
            totalSize.addAndGet(-current.entries.size());
        }
        WorldTable fresh = new WorldTable(worldEpoch);
        worlds.put(worldId, fresh);
        return fresh;
    }

    private synchronized Entry mint(WorldTable table, UUID uuid) {
        Entry existing = table.entries.get(uuid);
        if (existing != null) {
            return existing;
        }
        long minted = nextGeneration.getAndIncrement();
        String key = FrozenDeclarations.ENTITY_STATE_PREFIX + uuid.getMostSignificantBits()
            + ":" + uuid.getLeastSignificantBits() + ":" + minted;
        Entry entry = new Entry(minted, key);
        table.entries.put(uuid, entry);
        table.fifo.add(uuid);
        if (totalSize.incrementAndGet() > CAP) {
            evictOne(table);
        }
        return entry;
    }

    private void evictOne(WorldTable preferred) {
        UUID oldest = preferred.fifo.poll();
        if (oldest != null && preferred.entries.remove(oldest) != null) {
            totalSize.decrementAndGet();
            return;
        }
        for (WorldTable table : worlds.values()) {
            UUID candidate = table.fifo.poll();
            if (candidate != null && table.entries.remove(candidate) != null) {
                totalSize.decrementAndGet();
                return;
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
        WorldTable table = worlds.get(worldId);
        return table == null ? null : table.entries.get(uuid);
    }
}
