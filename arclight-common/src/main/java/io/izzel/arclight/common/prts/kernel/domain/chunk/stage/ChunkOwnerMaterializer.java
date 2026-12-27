/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The build/register split of one chunk holder generation: the pure build may run on a worker and
 * touches no live registry, the serial registration runs once, a repeated registration of the same
 * holder generation answers DUPLICATE without registering or publishing again, and a result of an
 * older holder generation is refused as stale. */
public final class ChunkOwnerMaterializer {

    /** The identity one materialization belongs to. */
    public record Key(long worldIncarnation, long holderGen, long chunkPos) {

        public Key {
            if (worldIncarnation < 0L || holderGen < 0L) {
                throw new IllegalArgumentException("a materialization cannot name a negative lineage");
            }
        }
    }

    /** A built object waiting for its serial registration. */
    public record Built(Key key, Object value) {

        public Built {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }

    /** What one registration did. */
    public enum Result {
        REGISTERED,
        DUPLICATE,
        STALE_GENERATION
    }

    /** One registration answer; a duplicate carries no second registration. */
    public record Outcome(Result result, Object value) {
    }

    private static final int BUILT_CAP = 65_536;
    private static final int BUILT_TARGET = 32_768;
    private static final int GENERATIONS_CAP = 262_144;

    private final Map<Key, Object> built = new LinkedHashMap<>();
    private final Long2LongOpenHashMap generations = new Long2LongOpenHashMap();
    private final Long2ObjectOpenHashMap<Object> keysByChunk = new Long2ObjectOpenHashMap<>();
    private final java.util.Set<Key> registered = new java.util.LinkedHashSet<>();
    private long registeredCount;
    private long duplicateCount;
    private long staleCount;

    {
        generations.defaultReturnValue(Long.MIN_VALUE);
    }

    /** Runs the pure build of one holder generation; a stale generation builds nothing. */
    public synchronized Built build(Key key, Supplier<Object> pureBuild) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(pureBuild, "pureBuild");
        long current = generations.get(key.chunkPos());
        if (current != Long.MIN_VALUE && key.holderGen() < current) {
            staleCount++;
            return null;
        }
        long nextGen = Math.max(current, key.holderGen());
        generations.put(key.chunkPos(), nextGen);
        if (current != Long.MIN_VALUE && nextGen > current) {
            evictOlderKeys(key.chunkPos(), nextGen);
        }
        Built built = new Built(key, pureBuild.get());
        this.built.put(key, built.value());
        trackKey(key);
        enforceCaps();
        return built;
    }

    /** Registers one built object on the serial thread, exactly once per holder generation. */
    public synchronized Outcome register(Built candidate, Consumer<Object> serialRegister) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(serialRegister, "serialRegister");
        Key key = candidate.key();
        long current = generations.get(key.chunkPos());
        if (current != Long.MIN_VALUE && key.holderGen() < current) {
            staleCount++;
            return new Outcome(Result.STALE_GENERATION, null);
        }
        if (registered.contains(key)) {
            duplicateCount++;
            return new Outcome(Result.DUPLICATE, built.getOrDefault(key, candidate.value()));
        }
        serialRegister.accept(candidate.value());
        registered.add(key);
        trackKey(key);
        long nextGen = Math.max(current, key.holderGen());
        generations.put(key.chunkPos(), nextGen);
        if (current != Long.MIN_VALUE && nextGen > current) {
            evictOlderKeys(key.chunkPos(), nextGen);
        }
        enforceCaps();
        registeredCount++;
        return new Outcome(Result.REGISTERED, candidate.value());
    }

    /** Advances one chunk's holder generation; an older generation can no longer register. */
    public synchronized void advanceGeneration(Key key) {
        Objects.requireNonNull(key, "key");
        long current = generations.get(key.chunkPos());
        long nextGen = Math.max(current, key.holderGen());
        generations.put(key.chunkPos(), nextGen);
        evictOlderKeys(key.chunkPos(), nextGen);
        if (generations.size() > GENERATIONS_CAP) {
            compactGenerations();
        }
    }

    @SuppressWarnings("unchecked")
    private void trackKey(Key key) {
        long chunkPos = key.chunkPos();
        Object existing = keysByChunk.get(chunkPos);
        if (existing == null) {
            keysByChunk.put(chunkPos, key);
        } else if (existing instanceof Key single) {
            if (!single.equals(key)) {
                List<Key> bucket = new ArrayList<>(2);
                bucket.add(single);
                bucket.add(key);
                keysByChunk.put(chunkPos, bucket);
            }
        } else {
            List<Key> bucket = (List<Key>) existing;
            if (!bucket.contains(key)) {
                bucket.add(key);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void untrackKey(Key key) {
        long chunkPos = key.chunkPos();
        Object existing = keysByChunk.get(chunkPos);
        if (existing == null) {
            return;
        }
        if (existing instanceof Key single) {
            if (single.equals(key)) {
                keysByChunk.remove(chunkPos);
            }
            return;
        }
        List<Key> bucket = (List<Key>) existing;
        bucket.remove(key);
        if (bucket.isEmpty()) {
            keysByChunk.remove(chunkPos);
        } else if (bucket.size() == 1) {
            keysByChunk.put(chunkPos, bucket.get(0));
        }
    }

    @SuppressWarnings("unchecked")
    private void evictOlderKeys(long chunkPos, long nextGen) {
        Object existing = keysByChunk.get(chunkPos);
        if (existing == null) {
            return;
        }
        if (existing instanceof Key single) {
            if (single.holderGen() < nextGen) {
                built.remove(single);
                registered.remove(single);
                keysByChunk.remove(chunkPos);
            }
            return;
        }
        List<Key> bucket = (List<Key>) existing;
        for (int i = bucket.size() - 1; i >= 0; i--) {
            Key k = bucket.get(i);
            if (k.holderGen() < nextGen) {
                built.remove(k);
                registered.remove(k);
                bucket.remove(i);
            }
        }
        if (bucket.isEmpty()) {
            keysByChunk.remove(chunkPos);
        } else if (bucket.size() == 1) {
            keysByChunk.put(chunkPos, bucket.get(0));
        }
    }

    private void enforceCaps() {
        if (built.size() > BUILT_CAP) {
            Iterator<Map.Entry<Key, Object>> it = built.entrySet().iterator();
            while (it.hasNext() && built.size() > BUILT_TARGET) {
                Key oldest = it.next().getKey();
                it.remove();
                registered.remove(oldest);
                untrackKey(oldest);
            }
        }
        if (registered.size() > BUILT_CAP) {
            Iterator<Key> it = registered.iterator();
            while (it.hasNext() && registered.size() > BUILT_TARGET) {
                Key oldest = it.next();
                it.remove();
                built.remove(oldest);
                untrackKey(oldest);
            }
        }
        if (generations.size() > GENERATIONS_CAP) {
            compactGenerations();
        }
    }

    private void compactGenerations() {
        Long2LongOpenHashMap retained = new Long2LongOpenHashMap(Math.max(64, keysByChunk.size()));
        retained.defaultReturnValue(Long.MIN_VALUE);
        var it = keysByChunk.keySet().iterator();
        while (it.hasNext()) {
            long pos = it.nextLong();
            long gen = generations.get(pos);
            if (gen != Long.MIN_VALUE) {
                retained.put(pos, gen);
            }
        }
        generations.clear();
        generations.putAll(retained);
        generations.trim(Math.max(1024, retained.size() * 2));
    }

    /** Current number of retained built entries. */
    public synchronized int retainedBuiltCount() {
        return built.size();
    }

    /** Current number of retained registered entries. */
    public synchronized int retainedRegisteredCount() {
        return registered.size();
    }

    /** Current number of tracked chunk generations. */
    public synchronized int trackedGenerationCount() {
        return generations.size();
    }

    public synchronized long registeredCount() {
        return registeredCount;
    }

    public synchronized long duplicateCount() {
        return duplicateCount;
    }

    public synchronized long staleCount() {
        return staleCount;
    }

    /** Drops every state; test and evidence code only. */
    public synchronized void reset() {
        built.clear();
        generations.clear();
        keysByChunk.clear();
        registered.clear();
        registeredCount = 0;
        duplicateCount = 0;
        staleCount = 0;
    }
}
