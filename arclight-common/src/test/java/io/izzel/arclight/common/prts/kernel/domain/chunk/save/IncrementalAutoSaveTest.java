/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.save;

import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime.IncrementalAutoSaveSession;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime.IncrementalAutoSaveSession.LevelEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class IncrementalAutoSaveTest {
    @Test
    void disconnectedPlayersCostNoSlotAndLevelsAdvanceDuringCooldown() {
        LevelEntry first = level("first", 513);
        LevelEntry second = level("second", 0);
        var session = new IncrementalAutoSaveSession(List.of("left", "online", "next"), List.of(first, second));
        List<String> visits = new ArrayList<>();
        assertEquals(256, IncrementalAutoSaveSession.CHUNK_SCAN_PER_TICK);
        assertEquals(24, IncrementalAutoSaveSession.CHUNK_DIRTY_ENCODE_PER_TICK);
        for (int tick = 0; tick <= 6; tick++) {
            int now = tick;
            boolean done = session.step(player -> {
                visits.add(now + "-" + player);
                return !player.equals("left");
            }, entry -> {
                visits.add(now + "-" + entry.chunkCursor);
                entry.chunkCursor = Math.min(entry.chunkKeys.length,
                    entry.chunkCursor + IncrementalAutoSaveSession.CHUNK_SCAN_PER_TICK);
                return true;
            }, entry -> visits.add(now + "-" + entry.worldId));
            assertEquals(tick == 6, done);
        }
        assertEquals(List.of("0-left", "0-online", "1-0", "2-256", "3-512", "4-next", "5-first", "6-second"),
            visits);
        assertIdle(session);
    }

    @Test
    void lastPlayerReportsCompletionEvenWithNoSaveableLevels() {
        var session = new IncrementalAutoSaveSession(List.of("last"), List.of());
        assertTrue(session.step(p -> true, entry -> fail(), entry -> fail()));
        assertIdle(session);
    }

    @Test
    void reentrantUnloadDoesNotDiscardTheNextWorld() {
        LevelEntry closing = level("closing", 2);
        LevelEntry live = level("live", 0);
        var session = new IncrementalAutoSaveSession(List.of(), List.of(closing, live));
        List<LevelEntry> finalized = new ArrayList<>();
        assertTrue(session.step(p -> fail(), entry -> {
            assertEquals(closing, entry);
            session.cancelWorld(entry.worldId);
            return false;
        }, finalized::add));
        assertEquals(List.of(live), finalized);
        assertIdle(session);
    }

    @Test
    void unloadAndForcedSavePreemptPendingWork() {
        LevelEntry active = level("active", 3);
        var session = new IncrementalAutoSaveSession(List.of(), List.of(level("gone", 4), active, level("last", 0)));
        session.cancelWorld("gone");
        assertFalse(session.step(p -> fail(), entry -> {
            assertEquals(active, entry);
            entry.chunkCursor++;
            return true;
        }, entry -> fail()));
        session.cancel();
        assertIdle(session);
        assertEquals(1, active.chunkCursor);
    }

    private static LevelEntry level(String id, int count) {
        return new LevelEntry(id, new Object(), new long[count]);
    }

    private static void assertIdle(IncrementalAutoSaveSession session) {
        assertTrue(session.isFinished());
        assertTrue(session.step(p -> fail(), e -> fail(), e -> fail()));
    }
}
