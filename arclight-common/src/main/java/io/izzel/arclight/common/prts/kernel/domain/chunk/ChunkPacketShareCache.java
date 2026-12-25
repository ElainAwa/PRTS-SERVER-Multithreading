/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Tick-scoped cache sharing serialized {@link ClientboundLevelChunkWithLightPacket} instances
 * across multiple players entering the same chunk at matching block and light revisions. */
public final class ChunkPacketShareCache {

    private record Entry(long gameTime, long blockRev, long lightRev,
                         ClientboundLevelChunkWithLightPacket packet) {
    }

    private static final class WorldBucket {
        final AtomicLong lastGameTime = new AtomicLong(Long.MIN_VALUE);
        final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>(256);

        void rotateIfNeeded(long gameTime) {
            long prev = lastGameTime.get();
            if (prev != gameTime && lastGameTime.compareAndSet(prev, gameTime)) {
                entries.clear();
            }
        }
    }

    private static final int MAX_ENTRIES_PER_WORLD = 4096;
    private static final ConcurrentHashMap<String, WorldBucket> WORLDS = new ConcurrentHashMap<>();
    private static final AtomicLong HITS = new AtomicLong();
    private static final AtomicLong MISSES = new AtomicLong();

    static {
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
            .registerWorldEvictListener(ChunkPacketShareCache::clearWorld);
    }

    private ChunkPacketShareCache() {
    }

    /** Returns a cached packet for the chunk if built in the current tick at identical revisions. */
    public static ClientboundLevelChunkWithLightPacket get(String worldId, long chunkKey,
                                                           long gameTime, long blockRev,
                                                           long lightRev) {
        if (worldId == null) {
            return null;
        }
        WorldBucket bucket = WORLDS.get(worldId);
        if (bucket == null) {
            MISSES.incrementAndGet();
            return null;
        }
        bucket.rotateIfNeeded(gameTime);
        Entry entry = bucket.entries.get(chunkKey);
        if (entry != null && entry.gameTime == gameTime
            && entry.blockRev == blockRev && entry.lightRev == lightRev) {
            HITS.incrementAndGet();
            return entry.packet;
        }
        MISSES.incrementAndGet();
        return null;
    }

    /** Stores a serialized packet for reuse by other players within the same tick. */
    public static void put(String worldId, long chunkKey, long gameTime, long blockRev,
                           long lightRev, ClientboundLevelChunkWithLightPacket packet) {
        if (worldId == null || packet == null) {
            return;
        }
        WorldBucket bucket = WORLDS.computeIfAbsent(worldId, ignored -> new WorldBucket());
        bucket.rotateIfNeeded(gameTime);
        if (bucket.entries.size() < MAX_ENTRIES_PER_WORLD) {
            bucket.entries.put(chunkKey, new Entry(gameTime, blockRev, lightRev, packet));
        }
    }

    /** Clears cached packets for one world on unload or test teardown. */
    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
        }
    }

    /** Clears all cached packets and counters (for tests). */
    public static void clearAll() {
        WORLDS.clear();
        HITS.set(0L);
        MISSES.set(0L);
    }

    public static long hits() {
        return HITS.get();
    }

    public static long misses() {
        return MISSES.get();
    }
}
