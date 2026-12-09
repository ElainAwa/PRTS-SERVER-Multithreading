/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.gameevent.GameEventListener;
import net.minecraft.world.phys.Vec3;
import org.bukkit.event.world.GenericGameEvent;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Tracks live GameEventListener chunk coordinates per ServerLevel so GameEventDispatcher and
 * worker event deferrals skip empty neighborhoods (even when distant Sculk sensors exist in the
 * same world) whenever no Bukkit GenericGameEvent plugin listeners are registered, and coordinates
 * between-tick DistanceManager polling throttling on ServerChunkCache.pollTask. */
public final class GameEventFastTrack {

    private static final long FIB_MIX = 0x9E3779B97F4A7C15L;

    private static final class LevelIndex {
        final AtomicInteger total = new AtomicInteger();
        final AtomicInteger unlocated = new AtomicInteger();
        final ConcurrentHashMap<Long, AtomicInteger> chunkCounts = new ConcurrentHashMap<>();
        final ConcurrentHashMap<GameEventListener, Long> listenerChunk = new ConcurrentHashMap<>();
    }

    private static final Map<ServerLevel, LevelIndex> LEVEL_INDEXES =
        Collections.synchronizedMap(new IdentityHashMap<>());
    private static final ThreadLocal<Boolean> SKIP_POLL_DM = new ThreadLocal<>();
    private static volatile BooleanSupplier neoForgeVanillaGameEventHasListeners;

    private GameEventFastTrack() {
    }

    /** Installs a platform probe returning true when NeoForge's VanillaGameEvent has listeners. */
    public static void installNeoForgeVanillaGameEventProbe(BooleanSupplier probe) {
        neoForgeVanillaGameEventHasListeners = probe;
    }

    /** Records one registered GameEventListener at its current chunk key (or unlocated fallback). */
    public static void noteRegistered(ServerLevel level, GameEventListener listener) {
        if (level == null || listener == null) {
            return;
        }
        LevelIndex idx = indexFor(level);
        idx.total.incrementAndGet();
        Optional<Vec3> pos = listener.getListenerSource().getPosition(level);
        if (pos.isPresent()) {
            Vec3 p = pos.get();
            long key = mix(SectionPos.blockToSectionCoord(p.x), SectionPos.blockToSectionCoord(p.z));
            Long prev = idx.listenerChunk.put(listener, key);
            if (prev != null) {
                decrementChunk(idx, prev);
            }
            idx.chunkCounts.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
        } else {
            idx.unlocated.incrementAndGet();
        }
    }

    /** Removes one unregistered GameEventListener from its chunk index. */
    public static void noteUnregistered(ServerLevel level, GameEventListener listener) {
        if (level == null || listener == null) {
            return;
        }
        LevelIndex idx = LEVEL_INDEXES.get(level);
        if (idx == null) {
            return;
        }
        idx.total.updateAndGet(v -> v > 0 ? v - 1 : 0);
        Long key = idx.listenerChunk.remove(listener);
        if (key != null) {
            decrementChunk(idx, key);
        } else {
            idx.unlocated.updateAndGet(v -> v > 0 ? v - 1 : 0);
        }
    }

    /** Returns true when no NeoForge VanillaGameEvent listener, no Bukkit GenericGameEvent
     * listener, and no vanilla GameEventListener exists within radius of pos. Fail-closed when the
     * platform probe is absent so mod VanillaGameEvent listeners are never skipped. */
    public static boolean canSkipFullGameEvent(ServerLevel level, Vec3 pos, int radius) {
        BooleanSupplier probe = neoForgeVanillaGameEventHasListeners;
        if (probe == null || probe.getAsBoolean()) {
            return false;
        }
        return canSkipGameEvent(level, pos, radius);
    }

    /** Returns true when no vanilla GameEventListener exists within radius of pos and no Bukkit
     * plugin listens to GenericGameEvent, making GameEventDispatcher.post an exact no-op. */
    public static boolean canSkipGameEvent(ServerLevel level, Vec3 pos, int radius) {
        if (level == null || pos == null) {
            return false;
        }
        if (GenericGameEvent.getHandlerList().getRegisteredListeners().length != 0) {
            return false;
        }
        LevelIndex idx = LEVEL_INDEXES.get(level);
        if (idx == null || idx.total.get() == 0) {
            return true;
        }
        if (idx.unlocated.get() > 0) {
            return false;
        }
        int minCx = SectionPos.blockToSectionCoord(pos.x - radius);
        int maxCx = SectionPos.blockToSectionCoord(pos.x + radius);
        int minCz = SectionPos.blockToSectionCoord(pos.z - radius);
        int maxCz = SectionPos.blockToSectionCoord(pos.z + radius);
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                AtomicInteger cnt = idx.chunkCounts.get(mix(cx, cz));
                if (cnt != null && cnt.get() > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Evicts a dynamically unloaded ServerLevel from the listener index. */
    public static void evictLevel(ServerLevel level) {
        if (level != null) {
            LEVEL_INDEXES.remove(level);
        }
    }

    /** Marks the current thread as inside a throttled ServerChunkCache.pollTask call. */
    public static void enterThrottledPollDm() {
        SKIP_POLL_DM.set(Boolean.TRUE);
    }

    /** Clears the throttled ServerChunkCache.pollTask marker. */
    public static void exitThrottledPollDm() {
        SKIP_POLL_DM.remove();
    }

    /** Returns true when runDistanceManagerUpdates should skip redundant between-tick work. */
    public static boolean shouldSkipPollDm() {
        return Boolean.TRUE.equals(SKIP_POLL_DM.get());
    }

    private static void decrementChunk(LevelIndex idx, long key) {
        AtomicInteger cnt = idx.chunkCounts.get(key);
        if (cnt != null && cnt.decrementAndGet() <= 0) {
            idx.chunkCounts.remove(key, cnt);
        }
    }

    private static long mix(int cx, int cz) {
        return ChunkPos.asLong(cx, cz) * FIB_MIX;
    }

    private static LevelIndex indexFor(ServerLevel level) {
        synchronized (LEVEL_INDEXES) {
            return LEVEL_INDEXES.computeIfAbsent(level, ignored -> new LevelIndex());
        }
    }
}
