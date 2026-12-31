/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.random;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Synchronized persistent table of keyed shared streams in first-use declaration order.
 * Each stream is created once per key and kept until explicitly retired.
 */
public final class SharedStreamTable {

    private final Map<StreamKey, SharedStream> streams = new LinkedHashMap<>();

    /**
     * Returns the stream of the given key, creating it on first use and never re-deriving it on
     * later lookups.
     *
     * @param key the key naming the stream
     * @return the stream of that key
     */
    public synchronized SharedStream stream(StreamKey key) {
        SharedStream existing = streams.get(key);
        if (existing != null) {
            return existing;
        }
        SharedStream created = new SharedStream(key);
        streams.put(key, created);
        return created;
    }

    /**
     * Returns the stream of the given key if it was already created.
     *
     * @param key the key naming the stream
     * @return the created stream or {@code null}
     */
    public synchronized SharedStream peek(StreamKey key) {
        return streams.get(key);
    }

    /** Removes one permanently retired stream so destroyed entities do not grow the table. */
    public synchronized boolean remove(StreamKey key) {
        return key != null && streams.remove(key) != null;
    }

    /** The number of streams created in this table. */
    public synchronized int size() {
        return streams.size();
    }

    /** The keys of the created streams in the order they were declared or first used. */
    public synchronized List<StreamKey> keys() {
        return List.copyOf(streams.keySet());
    }

    /**
     * Takes the versioned state of every stream in declaration order.
     *
     * @return one state per created stream, in declaration order
     */
    public synchronized List<StreamState> snapshot() {
        return streams.values().stream().map(SharedStream::snapshot).toList();
    }

    /**
     * Replaces this table's streams with the given snapshots; the next draws continue from the
     * recorded positions instead of reseeding, and the given order becomes the declaration order.
     *
     * @param states one state per stream, in declaration order
     */
    public synchronized void restoreState(List<StreamState> states) {
        Objects.requireNonNull(states, "states");
        streams.clear();
        for (StreamState state : states) {
            Objects.requireNonNull(state, "state");
            streams.put(state.key(), SharedStream.restore(state));
        }
    }

    /**
     * Rebuilds a table from snapshots; streams are restored exactly, including their gaussian cache
     * and fork count, and the given order becomes the declaration order of the restored table.
     *
     * @param states one state per stream, in declaration order
     * @return the restored table
     */
    public static SharedStreamTable restore(List<StreamState> states) {
        Objects.requireNonNull(states, "states");
        SharedStreamTable table = new SharedStreamTable();
        for (StreamState state : states) {
            Objects.requireNonNull(state, "state");
            table.streams.put(state.key(), SharedStream.restore(state));
        }
        return table;
    }
}
