/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Chunk-bucketed concurrent navigation subscription index replacing O(N) full-world
 * navigatingMobs scans during ServerLevel.sendBlockUpdated with O(local) lock-free probes. */
public final class SpatialNavigationIndex {

    private static final int MAX_INDEXED_CHUNKS_PER_PATH = 49;

    private static final ClassValue<Boolean> OVERRIDES_SHOULD_RECOMPUTE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> cur = type; cur != null && cur != net.minecraft.world.entity.ai.navigation.PathNavigation.class
                && cur != Object.class; cur = cur.getSuperclass()) {
                try {
                    cur.getDeclaredMethod("shouldRecomputePath", BlockPos.class);
                    return Boolean.TRUE;
                } catch (NoSuchMethodException ignored) {
                } catch (LinkageError | SecurityException ignored) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
    };

    /** Returns true when a PathNavigation subclass overrides shouldRecomputePath(BlockPos). */
    public static boolean overridesShouldRecomputePath(
            net.minecraft.world.entity.ai.navigation.PathNavigation nav) {
        return nav != null && OVERRIDES_SHOULD_RECOMPUTE.get(nav.getClass());
    }

    /** Registers a mob with custom PathNavigation.shouldRecomputePath directly into the fallback slab. */
    public void registerCustomFallback(Mob mob) {
        if (mob == null) {
            return;
        }
        int id = mob.getId();
        Bounds prev = this.activeByMobId.get(id);
        if (prev != null && prev.mob == mob && prev.fallback) {
            return;
        }
        if (prev != null) {
            removeFromBuckets(prev);
        }
        Bounds next = new Bounds(mob, 0, 0, 0, 0, true);
        this.activeByMobId.put(id, next);
        addToBuckets(next);
    }

    /** Duck bridge on ServerLevel exposing its SpatialNavigationIndex. */
    public interface Bridge {
        SpatialNavigationIndex prts$navigationIndex();
    }

    private record Bounds(Mob mob, int minCx, int maxCx, int minCz, int maxCz, boolean fallback) {
        boolean sameArea(int minCx, int maxCx, int minCz, int maxCz, boolean fallback) {
            return this.fallback == fallback
                && this.minCx == minCx && this.maxCx == maxCx
                && this.minCz == minCz && this.maxCz == maxCz;
        }
    }

    private volatile ConcurrentLongObjectMap<SpatialTrackerGrid.CompactSlab<Mob>> chunkBuckets =
        new ConcurrentLongObjectMap<>();
    private volatile SpatialTrackerGrid.CompactSlab<Mob> longPathFallback =
        new SpatialTrackerGrid.CompactSlab<>(8);
    private final ConcurrentHashMap<Integer, Bounds> activeByMobId = new ConcurrentHashMap<>();

    /** Subscribes a mob's active path footprint across the exact chunks that shouldRecomputePath may match. */
    public void updatePath(Mob mob, Path path) {
        if (mob == null) {
            return;
        }
        if (overridesShouldRecomputePath(mob.getNavigation())) {
            registerCustomFallback(mob);
            return;
        }
        if (path == null || path.isDone() || path.getNodeCount() <= 0) {
            unregister(mob);
            return;
        }
        Node end = path.getEndNode();
        if (end == null) {
            unregister(mob);
            return;
        }
        int nodeCount = path.getNodeCount();
        double midX = (end.x + mob.getX()) * 0.5D;
        double midZ = (end.z + mob.getZ()) * 0.5D;
        // Include a 1-chunk margin around the midpoint sphere so mob movement before next moveTo stays covered.
        double radius = nodeCount + 16.0D;
        int minCx = ((int) Math.floor(midX - radius)) >> 4;
        int maxCx = ((int) Math.floor(midX + radius)) >> 4;
        int minCz = ((int) Math.floor(midZ - radius)) >> 4;
        int maxCz = ((int) Math.floor(midZ + radius)) >> 4;
        int spanX = maxCx - minCx + 1;
        int spanZ = maxCz - minCz + 1;
        boolean fallback = spanX <= 0 || spanZ <= 0 || ((long) spanX * (long) spanZ) > MAX_INDEXED_CHUNKS_PER_PATH;
        int id = mob.getId();
        Bounds prev = this.activeByMobId.get(id);
        if (prev != null && prev.mob == mob && prev.sameArea(minCx, maxCx, minCz, maxCz, fallback)) {
            return;
        }
        if (prev != null) {
            removeFromBuckets(prev);
        }
        Bounds next = new Bounds(mob, minCx, maxCx, minCz, maxCz, fallback);
        this.activeByMobId.put(id, next);
        addToBuckets(next);
    }

    /** Subscribes explicit chunk bounds for a mob (primarily for tests and custom navigators). */
    public void subscribeChunkBox(Mob mob, int mobId, int minCx, int maxCx, int minCz, int maxCz) {
        if (mob == null) {
            return;
        }
        int spanX = maxCx - minCx + 1;
        int spanZ = maxCz - minCz + 1;
        boolean fallback = spanX <= 0 || spanZ <= 0 || ((long) spanX * (long) spanZ) > MAX_INDEXED_CHUNKS_PER_PATH;
        Bounds prev = this.activeByMobId.get(mobId);
        if (prev != null && prev.sameArea(minCx, maxCx, minCz, maxCz, fallback)) {
            return;
        }
        if (prev != null) {
            removeFromBuckets(prev);
        }
        Bounds next = new Bounds(mob, minCx, maxCx, minCz, maxCz, fallback);
        this.activeByMobId.put(mobId, next);
        addToBuckets(next);
    }

    /** Removes a mob's path subscription when navigation stops or the mob leaves the world. */
    public void unregister(Mob mob) {
        if (mob == null) {
            return;
        }
        unregisterById(mob.getId());
    }

    /** Removes a mob subscription by entity id. */
    public void unregisterById(int mobId) {
        Bounds prev = this.activeByMobId.remove(mobId);
        if (prev != null) {
            removeFromBuckets(prev);
        }
    }

    /** Returns only mobs whose active navigation covers the chunk of {@code pos}, plus long-path fallbacks. */
    public List<Mob> candidatesFor(BlockPos pos) {
        if (pos == null) {
            return Collections.emptyList();
        }
        return candidatesForChunk(pos.getX() >> 4, pos.getZ() >> 4);
    }

    /** Returns only mobs whose active navigation covers chunk (cx, cz), plus long-path fallbacks. */
    public List<Mob> candidatesForChunk(int cx, int cz) {
        SpatialTrackerGrid.CompactSlab<Mob> bucket = this.chunkBuckets.get(ChunkPos.asLong(cx, cz));
        boolean hasFallback = !this.longPathFallback.isEmpty();
        if ((bucket == null || bucket.isEmpty()) && !hasFallback) {
            return Collections.emptyList();
        }
        List<Mob> out = new ArrayList<>(bucket == null ? 4 : Math.max(4, bucket.size()));
        if (bucket != null) {
            bucket.collectInto(out);
        }
        if (hasFallback) {
            this.longPathFallback.collectInto(out);
        }
        return out;
    }

    public int activeSubscriptionCount() {
        return this.activeByMobId.size();
    }

    public void clear() {
        this.activeByMobId.clear();
        this.chunkBuckets = new ConcurrentLongObjectMap<>();
        this.longPathFallback = new SpatialTrackerGrid.CompactSlab<>(8);
    }

    private void addToBuckets(Bounds b) {
        if (b.mob == null) {
            return;
        }
        if (b.fallback) {
            this.longPathFallback.add(b.mob);
            return;
        }
        for (int cx = b.minCx; cx <= b.maxCx; cx++) {
            for (int cz = b.minCz; cz <= b.maxCz; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                while (true) {
                    SpatialTrackerGrid.CompactSlab<Mob> slab =
                        this.chunkBuckets.computeIfAbsent(key, () -> new SpatialTrackerGrid.CompactSlab<>(4));
                    if (slab.addIfActive(b.mob)) {
                        break;
                    }
                    this.chunkBuckets.remove(key, slab);
                }
            }
        }
    }

    private void removeFromBuckets(Bounds b) {
        if (b.fallback) {
            this.longPathFallback.remove(b.mob);
            return;
        }
        for (int cx = b.minCx; cx <= b.maxCx; cx++) {
            for (int cz = b.minCz; cz <= b.maxCz; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                SpatialTrackerGrid.CompactSlab<Mob> slab = this.chunkBuckets.get(key);
                if (slab != null && slab.removeAndRetireIfEmpty(b.mob)) {
                    this.chunkBuckets.remove(key, slab);
                }
            }
        }
    }

    /** Concurrent Set<Mob> drop-in for ServerLevel.navigatingMobs that keeps removal synchronized
     * with the SpatialNavigationIndex without ConcurrentModificationException. */
    public static final class ConcurrentNavigatingMobSet extends AbstractSet<Mob> {
        private final Set<Mob> delegate = ConcurrentHashMap.newKeySet();
        private final SpatialNavigationIndex index;

        public ConcurrentNavigatingMobSet(SpatialNavigationIndex index) {
            this.index = index;
        }

        @Override
        public boolean add(Mob mob) {
            if (mob == null) {
                return false;
            }
            boolean added = this.delegate.add(mob);
            if (added && overridesShouldRecomputePath(mob.getNavigation())) {
                this.index.registerCustomFallback(mob);
            }
            return added;
        }

        @Override
        public boolean remove(Object o) {
            boolean removed = this.delegate.remove(o);
            if (o instanceof Mob mob) {
                this.index.unregister(mob);
            }
            return removed;
        }

        @Override
        public boolean contains(Object o) {
            return o != null && this.delegate.contains(o);
        }

        @Override
        public Iterator<Mob> iterator() {
            return this.delegate.iterator();
        }

        @Override
        public int size() {
            return this.delegate.size();
        }

        @Override
        public void clear() {
            this.delegate.clear();
            this.index.clear();
        }
    }
}
