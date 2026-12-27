/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.light;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The convergence gate of a chunk's light sections: a boundary inflow change invalidates the
 * section and its horizontal neighbours, a late result of an older holder generation is refused,
 * and only a section whose converged revision caught its dirt and whose inflow is stable is
 * send-ready. Boundary propagation is nested here because it is one decision of this gate, not a
 * separate type the callers name. */
public final class LightConvergenceGate {

    /** One section of one holder generation of one world incarnation. */
    public record SectionKey(long worldIncarnation, long holderGen, long sectionPos) {

        public SectionKey {
            if (worldIncarnation < 0L || holderGen < 0L) {
                throw new IllegalArgumentException("a section key cannot name a negative lineage");
            }
        }
    }

    /** The pinned solve of one section. */
    public record Solve(SectionKey key, LightSectionRevision.SolveToken token) {
    }

    /** What one solve finish did. */
    public enum Finish {
        CONVERGED,
        SUCCESSOR_REQUIRED,
        STALE_GENERATION
    }

    private static final int METADATA_CAP = 65_536;
    private static final int METADATA_TARGET = 32_768;

    private final Map<SectionKey, LightSectionRevision> sections = new LinkedHashMap<>();
    private final Map<SectionKey, LightSectionRevision> heightmaps = new LinkedHashMap<>();
    private final Long2ObjectOpenHashMap<List<SectionKey>> sectionKeysByPos =
        new Long2ObjectOpenHashMap<>(256);
    private final Long2ObjectOpenHashMap<List<SectionKey>> heightmapKeysByPos =
        new Long2ObjectOpenHashMap<>(64);
    private final Map<Long, Long> holderGenerations = new LinkedHashMap<>();
    private final Set<Long> unloaded = new LinkedHashSet<>();
    private long invalidated;
    private long staleResults;
    private long published;
    private long halfLit;

    public LightSectionRevision revision(SectionKey key) {
        return revision(key, LightSectionRevision.Kind.LIGHT);
    }

    public synchronized LightSectionRevision revision(SectionKey key,
                                                      LightSectionRevision.Kind kind) {
        Objects.requireNonNull(key, "key");
        boolean isLight = kind == LightSectionRevision.Kind.LIGHT;
        Map<SectionKey, LightSectionRevision> map = isLight ? sections : heightmaps;
        LightSectionRevision existing = map.get(key);
        if (existing != null) {
            return existing;
        }
        LightSectionRevision created = new LightSectionRevision(kind);
        map.put(key, created);
        Long2ObjectOpenHashMap<List<SectionKey>> byPos =
            isLight ? sectionKeysByPos : heightmapKeysByPos;
        List<SectionKey> bucket = byPos.get(key.sectionPos());
        if (bucket == null) {
            bucket = new ArrayList<>(1);
            byPos.put(key.sectionPos(), bucket);
        }
        bucket.add(key);
        return created;
    }

    /** Raises one section's dirt; the holder generation stays the section key's own. */
    public synchronized void markDirty(SectionKey key, long revision) {
        revision(key).markDirty(revision);
        holderGenerations.merge(key.sectionPos(), key.holderGen(), Math::max);
        evictInactiveGenerationsIfOversized();
    }

    /**
     * A neighbour boundary inflow change invalidates the section and its horizontal neighbours,
     * including the sections of the adjacent chunks, and never clears their dirt.
     */
    public synchronized int boundaryInflow(long sectionPos, long inflowVersion) {
        int x = (int) (sectionPos & 0x3FFFFFL);
        int z = (int) ((sectionPos >> 22) & 0x3FFFFFL);
        long xBits = sectionPos & 0x3FFFFFL;
        long zBits = ((sectionPos >> 22) & 0x3FFFFFL) << 22;
        long y = sectionPos & ~0x3FFFFFL & ~(0x3FFFFFL << 22);
        int affected = 0;
        affected += markNeighbourInflow(sectionPos, inflowVersion);
        affected += markNeighbourInflow(((long) (x + 1) & 0x3FFFFFL) | zBits | y, inflowVersion);
        affected += markNeighbourInflow(((long) (x - 1) & 0x3FFFFFL) | zBits | y, inflowVersion);
        affected += markNeighbourInflow(xBits | (((long) (z + 1) & 0x3FFFFFL) << 22) | y, inflowVersion);
        affected += markNeighbourInflow(xBits | (((long) (z - 1) & 0x3FFFFFL) << 22) | y, inflowVersion);
        if (affected > 0) {
            invalidated++;
        }
        return affected;
    }

    private int markNeighbourInflow(long neighbour, long inflowVersion) {
        int affected = 0;
        List<SectionKey> lightKeys = sectionKeysByPos.get(neighbour);
        if (lightKeys != null) {
            for (int i = 0, n = lightKeys.size(); i < n; i++) {
                LightSectionRevision rev = sections.get(lightKeys.get(i));
                if (rev != null) {
                    rev.noteBoundaryInflow(inflowVersion);
                    affected++;
                }
            }
        }
        List<SectionKey> hmKeys = heightmapKeysByPos.get(neighbour);
        if (hmKeys != null) {
            for (int i = 0, n = hmKeys.size(); i < n; i++) {
                LightSectionRevision rev = heightmaps.get(hmKeys.get(i));
                if (rev != null) {
                    rev.noteBoundaryInflow(inflowVersion);
                    affected++;
                }
            }
        }
        return affected;
    }

    /** Pins one section solve; a solve of an older holder generation is refused. */
    public synchronized Solve beginSolve(SectionKey key) {
        Objects.requireNonNull(key, "key");
        Long current = holderGenerations.get(key.sectionPos());
        if (current != null && key.holderGen() < current || unloaded.contains(key.sectionPos())) {
            staleResults++;
            return null;
        }
        LightSectionRevision.SolveToken token = revision(key).beginSolve();
        return token == null ? null : new Solve(key, token);
    }

    /** Finishes one solve; the result is stale, a successor is owed, or the section converged. */
    public synchronized Finish finishSolve(Solve solve) {
        Objects.requireNonNull(solve, "solve");
        SectionKey key = solve.key();
        Long current = holderGenerations.get(key.sectionPos());
        if (current != null && key.holderGen() < current || unloaded.contains(key.sectionPos())) {
            staleResults++;
            return Finish.STALE_GENERATION;
        }
        LightSectionRevision section = revision(key);
        if (!section.converge(solve.token())) {
            section.endWithSuccessor();
            return Finish.SUCCESSOR_REQUIRED;
        }
        return Finish.CONVERGED;
    }

    /** The section is send-ready only when its settled revision caught its dirt and no successor
     * is owed; a half-lit section is refused and counted, never published. */
    public synchronized boolean sendReady(SectionKey key) {
        Objects.requireNonNull(key, "key");
        Long current = holderGenerations.get(key.sectionPos());
        if (current != null && key.holderGen() < current || unloaded.contains(key.sectionPos())) {
            staleResults++;
            return false;
        }
        LightSectionRevision section = sections.get(key);
        if (section == null || section.halfLit() || !section.converged()) {
            halfLit++;
            return false;
        }
        published++;
        return true;
    }

    /** Advances one chunk's holder generation and drops its sections: a late result is refused. */
    public synchronized void advanceGeneration(long sectionPos, long holderGen) {
        Long current = holderGenerations.get(sectionPos);
        if (current != null && holderGen <= current) {
            return;
        }
        holderGenerations.put(sectionPos, holderGen);
        unloaded.remove(sectionPos);
        evictOlderThan(sectionPos, holderGen, sections, sectionKeysByPos);
        evictOlderThan(sectionPos, holderGen, heightmaps, heightmapKeysByPos);
        evictInactiveGenerationsIfOversized();
    }

    /** Marks one chunk unloaded; every later solve of it is refused instead of completed. */
    public synchronized void unload(long sectionPos) {
        unloaded.add(sectionPos);
        evictAll(sectionPos, sections, sectionKeysByPos);
        evictAll(sectionPos, heightmaps, heightmapKeysByPos);
        if (unloaded.size() > METADATA_CAP) {
            Iterator<Long> it = unloaded.iterator();
            while (it.hasNext() && unloaded.size() > METADATA_TARGET) {
                it.next();
                it.remove();
            }
        }
        evictInactiveGenerationsIfOversized();
    }

    private void evictInactiveGenerationsIfOversized() {
        if (holderGenerations.size() <= METADATA_CAP) {
            return;
        }
        Iterator<Map.Entry<Long, Long>> it = holderGenerations.entrySet().iterator();
        while (it.hasNext() && holderGenerations.size() > METADATA_TARGET) {
            long pos = it.next().getKey();
            if (!sectionKeysByPos.containsKey(pos) && !heightmapKeysByPos.containsKey(pos)) {
                it.remove();
            }
        }
    }

    /** Current number of retained unloaded section markers. */
    public synchronized int unloadedCount() {
        return unloaded.size();
    }

    /** Current number of retained section holder generation entries. */
    public synchronized int trackedGenerationCount() {
        return holderGenerations.size();
    }

    private static void evictOlderThan(long sectionPos, long holderGen,
                                       Map<SectionKey, LightSectionRevision> map,
                                       Long2ObjectOpenHashMap<List<SectionKey>> byPos) {
        List<SectionKey> bucket = byPos.get(sectionPos);
        if (bucket == null) {
            return;
        }
        for (int i = bucket.size() - 1; i >= 0; i--) {
            SectionKey k = bucket.get(i);
            if (k.holderGen() < holderGen) {
                map.remove(k);
                bucket.remove(i);
            }
        }
        if (bucket.isEmpty()) {
            byPos.remove(sectionPos);
        }
    }

    private static void evictAll(long sectionPos, Map<SectionKey, LightSectionRevision> map,
                                 Long2ObjectOpenHashMap<List<SectionKey>> byPos) {
        List<SectionKey> bucket = byPos.remove(sectionPos);
        if (bucket == null) {
            return;
        }
        for (int i = 0, n = bucket.size(); i < n; i++) {
            map.remove(bucket.get(i));
        }
    }

    public synchronized long invalidatedSections() {
        return invalidated;
    }

    public synchronized long staleResults() {
        return staleResults;
    }

    public synchronized long publishedSections() {
        return published;
    }

    public synchronized long halfLitSections() {
        return halfLit;
    }

    /** The section and its horizontal neighbours, across the chunk boundary at the same height. */
    public static List<Long> neighbours(long sectionPos) {
        int x = (int) (sectionPos & 0x3FFFFFL);
        int z = (int) ((sectionPos >> 22) & 0x3FFFFFL);
        long xBits = sectionPos & 0x3FFFFFL;
        long zBits = ((sectionPos >> 22) & 0x3FFFFFL) << 22;
        long y = sectionPos & ~0x3FFFFFL & ~(0x3FFFFFL << 22);
        List<Long> neighbours = new ArrayList<>(5);
        neighbours.add(sectionPos);
        neighbours.add(((long) (x + 1) & 0x3FFFFFL) | zBits | y);
        neighbours.add(((long) (x - 1) & 0x3FFFFFL) | zBits | y);
        neighbours.add(xBits | (((long) (z + 1) & 0x3FFFFFL) << 22) | y);
        neighbours.add(xBits | (((long) (z - 1) & 0x3FFFFFL) << 22) | y);
        return List.copyOf(neighbours);
    }
}
