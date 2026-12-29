/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.save;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrebuiltChunkBatchTest {
    @Test
    void samePositionInAnotherWorldCannotConsumeAnEncoding() {
        var batch = new PrebuiltChunkBatch<Chunk, String>(2);
        Chunk first = new Chunk(5);
        Chunk replacement = new Chunk(5);
        batch.put(first, 3, "first");
        assertNull(batch.take(replacement, 3));
        assertEquals("first", batch.take(first, 3));
        assertNull(batch.take(first, 3));
        batch.put(first, 4, "before edit");
        assertNull(batch.take(first, 5));
        assertNull(batch.take(first, 4));
    }

    @Test
    void onlyQueuedInstancesMayAdvanceTheBoundedWave() {
        var batch = new PrebuiltChunkBatch<Chunk, String>(2);
        List<Chunk> chunks = List.of(new Chunk(1), new Chunk(2), new Chunk(3), new Chunk(4));
        batch.queueTail(chunks, 1);
        assertTrue(batch.nextWave(new Chunk(4), 2).isEmpty());
        assertTrue(batch.nextWave(chunks.getFirst(), 2).isEmpty());
        assertEquals(chunks.subList(1, 3), batch.nextWave(chunks.getLast(), 2));
        assertTrue(batch.nextWave(chunks.get(2), 2).isEmpty());
        assertSame(chunks.getLast(), batch.nextWave(chunks.getLast(), 2).getFirst());
        assertTrue(batch.nextWave(chunks.getLast(), 2).isEmpty());
    }

    @Test
    void dirtyClearRetainsNewerEditsIncludingOnesInsideTheSetter() {
        var dirty = new SaveParallelRuntime.DirtyRevision() {
            private long revision = 3;

            @Override
            public long prts$dirtyRevision() {
                return revision;
            }

            @Override
            public long prts$markDirtyRevision() {
                return ++revision;
            }
        };
        List<Boolean> writes = new ArrayList<>();
        dirty.prts$clearIfCurrent(2, writes::add);
        assertTrue(writes.isEmpty());
        dirty.prts$clearIfCurrent(3, flag -> {
            if (!flag) {
                dirty.prts$markDirtyRevision();
            }
            writes.add(flag);
        });
        assertEquals(List.of(false, true), writes);
        dirty.prts$clearIfCurrent(4, writes::add);
        assertEquals(List.of(false, true, false), writes);
    }

    private record Chunk(long position) {
    }
}
