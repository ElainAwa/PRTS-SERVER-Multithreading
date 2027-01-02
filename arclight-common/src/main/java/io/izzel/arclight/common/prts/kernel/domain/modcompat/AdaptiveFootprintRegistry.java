/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Per-world adaptive chunk footprint registry remembering extra chunks written by a mod topology
 * or lane group so subsequent ticks merge intersecting islands ahead of execution. */
public final class AdaptiveFootprintRegistry {

    private static final int MAX_LEARNED_CHUNKS_PER_KEY = 32;
    private static final int MAX_KEYS_PER_WORLD = 16_384;

    private static final ConcurrentHashMap<String, ConcurrentHashMap<String, LongOpenHashSet>> WORLDS =
        new ConcurrentHashMap<>();
    private static final AtomicLong VERSION = new AtomicLong(1L);

    private AdaptiveFootprintRegistry() {
    }

    /** Monotonic version bumped whenever learned chunk footprints change. */
    public static long version() {
        return VERSION.get();
    }

    /** Bumps the monotonic topology version so cached wave plans rebuild after structural escapes. */
    public static void bumpVersion() {
        VERSION.incrementAndGet();
    }

    /** Fast check for whether {@code worldId} has any learned adaptive chunk footprints. */
    public static boolean hasWorld(String worldId) {
        return !WORLDS.isEmpty() && worldId != null && WORLDS.containsKey(worldId);
    }

    /** Records that {@code footprintKey} in {@code worldId} wrote to {@code chunkKey} so future
     * wave partitions include it before dispatching workers. */
    public static void recordChunk(String worldId, String footprintKey, long chunkKey) {
        if (worldId == null || footprintKey == null || footprintKey.isEmpty()) {
            return;
        }
        ConcurrentHashMap<String, LongOpenHashSet> worldMap =
            WORLDS.computeIfAbsent(worldId, ignored -> new ConcurrentHashMap<>());
        if (worldMap.size() >= MAX_KEYS_PER_WORLD && !worldMap.containsKey(footprintKey)) {
            return;
        }
        LongOpenHashSet set = worldMap.computeIfAbsent(footprintKey, ignored -> new LongOpenHashSet(8));
        synchronized (set) {
            if (set.size() < MAX_LEARNED_CHUNKS_PER_KEY && set.add(chunkKey)) {
                VERSION.incrementAndGet();
            }
        }
    }

    /** Copies any previously learned chunks for {@code (worldId, footprintKey)} into {@code dest}. */
    public static void copyInto(String worldId, String footprintKey, LongOpenHashSet dest) {
        if (worldId == null || footprintKey == null || dest == null) {
            return;
        }
        ConcurrentHashMap<String, LongOpenHashSet> worldMap = WORLDS.get(worldId);
        if (worldMap == null) {
            return;
        }
        LongOpenHashSet set = worldMap.get(footprintKey);
        if (set == null) {
            return;
        }
        synchronized (set) {
            var it = set.iterator();
            while (it.hasNext()) {
                dest.add(it.nextLong());
            }
        }
    }

    /** Evicts all adaptive footprints for a world when that dimension unloads. */
    public static void evictWorld(String worldId) {
        if (worldId != null && WORLDS.remove(worldId) != null) {
            VERSION.incrementAndGet();
        }
    }

    /** Clears all footprints across all worlds (intended for tests). */
    public static void resetForTests() {
        WORLDS.clear();
        VERSION.incrementAndGet();
    }
}
