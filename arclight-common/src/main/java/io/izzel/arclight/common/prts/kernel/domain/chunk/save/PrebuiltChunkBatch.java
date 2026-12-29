/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.save;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Holds speculative encodings for one save invocation on its calling thread.
 *
 * <p>A chunk can be replaced or dirtied by a callback between serialization and the actual write.
 * A miss leaves the ordinary serializer responsible for the current value.
 */
public final class PrebuiltChunkBatch<C, T> {
    private final IdentityHashMap<C, Encoded<T>> tags;
    private List<C> queue = List.of();
    private Set<C> queued = Set.of();
    private int cursor;

    public PrebuiltChunkBatch(int capacity) {
        tags = new IdentityHashMap<>(capacity);
    }

    public void put(C chunk, long revision, T tag) {
        tags.put(chunk, new Encoded<>(revision, tag));
    }

    public boolean contains(C chunk) {
        return tags.containsKey(chunk);
    }

    /** Consumes at most one tag and discards stale data even on a miss. */
    public T take(C chunk, long currentRevision) {
        Encoded<T> entry = tags.remove(chunk);
        return entry != null && entry.revision == currentRevision ? entry.tag : null;
    }

    /** Defers the tail without copying chunk data into another world or another invocation. */
    public void queueTail(List<C> chunks, int from) {
        queue = chunks;
        cursor = from;
        queued = Collections.newSetFromMap(new IdentityHashMap<>(chunks.size() - from));
        queued.addAll(chunks.subList(from, chunks.size()));
    }

    /** Returns the next bounded wave only while the requested instance still needs encoding. */
    public List<C> nextWave(C requested, int size) {
        if (cursor >= queue.size() || !queued.contains(requested)) {
            return List.of();
        }
        if (tags.size() >= size * 2) {
            tags.clear();
        }
        int end = Math.min(queue.size(), cursor + size);
        List<C> wave = queue.subList(cursor, end);
        wave.forEach(queued::remove);
        cursor = end;
        return wave;
    }

    private record Encoded<T>(long revision, T tag) {
    }
}
