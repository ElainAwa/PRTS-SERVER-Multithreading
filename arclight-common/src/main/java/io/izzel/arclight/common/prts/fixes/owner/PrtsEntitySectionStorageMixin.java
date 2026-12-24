/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.google.common.collect.ImmutableList;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ConcurrentLongObjectMap;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/** Lock-free primitive-long EntitySectionStorage reads backed by sharded copy-on-write tables. */
@Mixin(EntitySectionStorage.class)
public abstract class PrtsEntitySectionStorageMixin<T extends EntityAccess>
        implements EntityCollisionIndex.StorageBridge {

    @Shadow
    @Final
    private Class<T> entityClass;

    @Shadow
    @Final
    private Long2ObjectFunction<Visibility> intialSectionVisibility;

    @Shadow
    @Final
    private Long2ObjectMap<EntitySection<T>> sections;

    @Shadow
    @Final
    private LongSortedSet sectionIds;

    @Unique
    private final ConcurrentLongObjectMap<EntitySection<T>> prts$sections =
        new ConcurrentLongObjectMap<>();

    @Unique
    private final ConcurrentLongObjectMap<ConcurrentLongObjectMap.SectionBucket<EntitySection<T>>> prts$chunkBuckets =
        new ConcurrentLongObjectMap<>();

    @Unique
    private volatile long[] prts$sortedIds = new long[0];

    @Unique
    @SuppressWarnings("unchecked")
    private volatile EntitySection<T>[] prts$sortedSections = new EntitySection[0];

    @Unique
    private volatile boolean prts$dirty;

    @Unique
    private void prts$ensureSorted() {
        if (!this.prts$dirty) {
            return;
        }
        synchronized (this) {
            if (!this.prts$dirty) {
                return;
            }
            this.prts$rebuildSortedIds();
            this.prts$dirty = false;
        }
    }

    @Unique
    @SuppressWarnings("unchecked")
    private void prts$rebuildSortedIds() {
        long[] ids = this.sectionIds.toLongArray();
        EntitySection<T>[] secs = new EntitySection[ids.length];
        for (int i = 0; i < ids.length; i++) {
            secs[i] = this.prts$sections.get(ids[i]);
        }
        this.prts$sortedSections = secs;
        this.prts$sortedIds = ids;
    }

    @Unique
    private static int prts$lowerBound(long[] ids, long target) {
        int pos = Arrays.binarySearch(ids, target);
        return pos >= 0 ? pos : -pos - 1;
    }

    /** @author PRTS @reason Lock-free range scan over sharded primitive-long chunk buckets. */
    @Overwrite
    public void forEachAccessibleNonEmptySection(
            AABB box, AbortableIterationConsumer<EntitySection<T>> consumer) {
        int minX = SectionPos.posToSectionCoord(box.minX - 2.0D);
        int minY = SectionPos.posToSectionCoord(box.minY - 4.0D);
        int minZ = SectionPos.posToSectionCoord(box.minZ - 2.0D);
        int maxX = SectionPos.posToSectionCoord(box.maxX + 2.0D);
        int maxY = SectionPos.posToSectionCoord(box.maxY + 0.0D);
        int maxZ = SectionPos.posToSectionCoord(box.maxZ + 2.0D);
        long spanX = (long) maxX - minX + 1L;
        long spanZ = (long) maxZ - minZ + 1L;
        if (spanX > 0L && spanZ > 0L && spanX * spanZ <= 1024L) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> bucket =
                        this.prts$chunkBuckets.get(ChunkPos.asLong(x, z));
                    if (bucket == null) {
                        continue;
                    }
                    int[] ys = bucket.ys();
                    EntitySection<T>[] chunkArr = bucket.sections();
                    for (int i = 0; i < ys.length; i++) {
                        int y = ys[i];
                        if (y < minY || y > maxY) {
                            continue;
                        }
                        EntitySection<T> section = chunkArr[i];
                        if (section != null && !section.isEmpty() && section.getStatus().isAccessible()
                            && consumer.accept(section).shouldAbort()) {
                            return;
                        }
                    }
                }
            }
            return;
        }
        this.prts$ensureSorted();
        long[] ids = this.prts$sortedIds;
        EntitySection<T>[] secs = this.prts$sortedSections;
        if (ids.length == 0) {
            return;
        }
        boolean aligned = secs.length == ids.length;
        for (int x = minX; x <= maxX; x++) {
            long low = SectionPos.asLong(x, 0, 0);
            long highExclusive = SectionPos.asLong(x, -1, -1) + 1L;
            int idx = prts$lowerBound(ids, low);
            while (idx < ids.length) {
                long sectionKey = ids[idx];
                if (sectionKey >= highExclusive) {
                    break;
                }
                int y = SectionPos.y(sectionKey);
                int z = SectionPos.z(sectionKey);
                if (y >= minY && y <= maxY && z >= minZ && z <= maxZ) {
                    EntitySection<T> section = aligned ? secs[idx] : this.prts$sections.get(sectionKey);
                    if (section != null && !section.isEmpty() && section.getStatus().isAccessible()
                        && consumer.accept(section).shouldAbort()) {
                        return;
                    }
                }
                idx++;
            }
        }
    }

    /** @author PRTS @reason O(1) lock-free per-chunk section lookup without rebuilding global sortedIds. */
    @Overwrite
    public LongStream getExistingSectionPositionsInChunk(long chunkKey) {
        ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> bucket = this.prts$chunkBuckets.get(chunkKey);
        if (bucket == null || bucket.ids().length == 0) {
            return LongStream.empty();
        }
        return Arrays.stream(bucket.ids());
    }

    /** @author PRTS @reason O(1) lock-free per-chunk section lookup via primitive-long bucket. */
    @Overwrite
    public Stream<EntitySection<T>> getExistingSectionsInChunk(long chunkKey) {
        ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> bucket = this.prts$chunkBuckets.get(chunkKey);
        if (bucket == null || bucket.sections().length == 0) {
            return Stream.empty();
        }
        EntitySection<T>[] secs = bucket.sections();
        if (secs.length == 1) {
            return Stream.of(secs[0]);
        }
        return Arrays.stream(secs);
    }

    /** @author PRTS @reason Lock-free fast path with synchronised section creation. */
    @Overwrite
    public EntitySection<T> getOrCreateSection(long sectionKey) {
        EntitySection<T> existing = this.prts$sections.get(sectionKey);
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = this.prts$sections.get(sectionKey);
            if (existing != null) {
                return existing;
            }
            long chunkKey = ChunkPos.asLong(SectionPos.x(sectionKey), SectionPos.z(sectionKey));
            Visibility visibility = this.intialSectionVisibility.get(chunkKey);
            EntitySection<T> created = new EntitySection<>(this.entityClass, visibility);
            this.sections.put(sectionKey, created);
            this.sectionIds.add(sectionKey);
            this.prts$sections.put(sectionKey, created);
            this.prts$addChunkSectionId(chunkKey, sectionKey, created);
            this.prts$dirty = true;
            return created;
        }
    }

    @Unique
    @SuppressWarnings("unchecked")
    private void prts$addChunkSectionId(long chunkKey, long sectionKey, EntitySection<T> section) {
        ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> curBucket = this.prts$chunkBuckets.get(chunkKey);
        int y = SectionPos.y(sectionKey);
        if (curBucket == null || curBucket.ids().length == 0) {
            EntitySection<T>[] secs = new EntitySection[]{section};
            this.prts$chunkBuckets.put(chunkKey,
                new ConcurrentLongObjectMap.SectionBucket<>(new long[]{sectionKey}, new int[]{y}, secs));
            return;
        }
        long[] cur = curBucket.ids();
        int pos = Arrays.binarySearch(cur, sectionKey);
        if (pos >= 0) {
            return;
        }
        int ins = -pos - 1;
        long[] nextKeys = new long[cur.length + 1];
        System.arraycopy(cur, 0, nextKeys, 0, ins);
        nextKeys[ins] = sectionKey;
        System.arraycopy(cur, ins, nextKeys, ins + 1, cur.length - ins);
        int[] curYs = curBucket.ys();
        int[] nextYs = new int[cur.length + 1];
        System.arraycopy(curYs, 0, nextYs, 0, ins);
        nextYs[ins] = y;
        System.arraycopy(curYs, ins, nextYs, ins + 1, cur.length - ins);
        EntitySection<T>[] curSecs = curBucket.sections();
        EntitySection<T>[] nextSecs = new EntitySection[cur.length + 1];
        System.arraycopy(curSecs, 0, nextSecs, 0, ins);
        nextSecs[ins] = section;
        System.arraycopy(curSecs, ins, nextSecs, ins + 1, cur.length - ins);
        this.prts$chunkBuckets.put(chunkKey,
            new ConcurrentLongObjectMap.SectionBucket<>(nextKeys, nextYs, nextSecs));
    }

    @Unique
    @SuppressWarnings("unchecked")
    private void prts$removeChunkSectionId(long chunkKey, long sectionKey) {
        ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> curBucket = this.prts$chunkBuckets.get(chunkKey);
        if (curBucket == null) {
            return;
        }
        long[] cur = curBucket.ids();
        int pos = Arrays.binarySearch(cur, sectionKey);
        if (pos < 0) {
            return;
        }
        if (cur.length == 1) {
            this.prts$chunkBuckets.remove(chunkKey);
            return;
        }
        long[] nextKeys = new long[cur.length - 1];
        System.arraycopy(cur, 0, nextKeys, 0, pos);
        System.arraycopy(cur, pos + 1, nextKeys, pos, cur.length - pos - 1);
        int[] curYs = curBucket.ys();
        int[] nextYs = new int[cur.length - 1];
        System.arraycopy(curYs, 0, nextYs, 0, pos);
        System.arraycopy(curYs, pos + 1, nextYs, pos, cur.length - pos - 1);
        EntitySection<T>[] curSecs = curBucket.sections();
        EntitySection<T>[] nextSecs = new EntitySection[cur.length - 1];
        System.arraycopy(curSecs, 0, nextSecs, 0, pos);
        System.arraycopy(curSecs, pos + 1, nextSecs, pos, cur.length - pos - 1);
        this.prts$chunkBuckets.put(chunkKey,
            new ConcurrentLongObjectMap.SectionBucket<>(nextKeys, nextYs, nextSecs));
    }

    /** @author PRTS @reason Lock-free section lookup. */
    @Overwrite
    @Nullable
    public EntitySection<T> getSection(long sectionKey) {
        return this.prts$sections.get(sectionKey);
    }

    /** @author PRTS @reason Read existing chunk keys from the volatile snapshot without racing mutations. */
    @Overwrite
    public LongSet getAllChunksWithExistingSections() {
        this.prts$ensureSorted();
        long[] ids = this.prts$sortedIds;
        LongSet chunks = new LongOpenHashSet();
        for (long key : ids) {
            chunks.add(ChunkPos.asLong(SectionPos.x(key), SectionPos.z(key)));
        }
        return chunks;
    }

    /** @author PRTS @reason Synchronise section removal across backing maps and sorted snapshot. */
    @Overwrite
    public synchronized void remove(long sectionKey) {
        this.sections.remove(sectionKey);
        this.prts$sections.remove(sectionKey);
        this.prts$removeChunkSectionId(ChunkPos.asLong(SectionPos.x(sectionKey), SectionPos.z(sectionKey)),
            sectionKey);
        if (this.sectionIds.remove(sectionKey)) {
            this.prts$dirty = true;
        }
    }

    /** @author PRTS @reason Read count lock-free from primitive-long map. */
    @Overwrite
    public int count() {
        return this.prts$sections.size();
    }

    @Override
    public List<VoxelShape> prts$collectHardEntityCollisions(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable Collection<? extends Entity> partEntities) {
        int secMinX = SectionPos.posToSectionCoord(minX - 2.0D);
        int secMinY = SectionPos.posToSectionCoord(minY - 4.0D);
        int secMinZ = SectionPos.posToSectionCoord(minZ - 2.0D);
        int secMaxX = SectionPos.posToSectionCoord(maxX + 2.0D);
        int secMaxY = SectionPos.posToSectionCoord(maxY + 0.0D);
        int secMaxZ = SectionPos.posToSectionCoord(maxZ + 2.0D);
        long spanX = (long) secMaxX - secMinX + 1L;
        long spanZ = (long) secMaxZ - secMinZ + 1L;
        ImmutableList.Builder<VoxelShape> builder = null;
        if (spanX > 0L && spanZ > 0L && spanX * spanZ <= 1024L) {
            for (int x = secMinX; x <= secMaxX; x++) {
                for (int z = secMinZ; z <= secMaxZ; z++) {
                    ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> bucket =
                        this.prts$chunkBuckets.get(ChunkPos.asLong(x, z));
                    if (bucket == null) {
                        continue;
                    }
                    int[] ys = bucket.ys();
                    EntitySection<T>[] chunkArr = bucket.sections();
                    for (int i = 0; i < ys.length; i++) {
                        int y = ys[i];
                        if (y < secMinY || y > secMaxY) {
                            continue;
                        }
                        EntitySection<T> section = chunkArr[i];
                        if (section == null || section.isEmpty() || !section.getStatus().isAccessible()) {
                            continue;
                        }
                        EntityAccess[] collidables = ((EntityCollisionIndex.SectionBridge) section)
                            .prts$collidableEntities();
                        if (collidables.length != 0) {
                            builder = EntityCollisionIndex.collectFromArray(
                                collidables, minX, minY, minZ, maxX, maxY, maxZ, entity, builder);
                        }
                    }
                }
            }
        } else {
            this.prts$ensureSorted();
            long[] ids = this.prts$sortedIds;
            EntitySection<T>[] secs = this.prts$sortedSections;
            if (ids.length != 0) {
                boolean aligned = secs.length == ids.length;
                for (int x = secMinX; x <= secMaxX; x++) {
                    long low = SectionPos.asLong(x, 0, 0);
                    long highExclusive = SectionPos.asLong(x, -1, -1) + 1L;
                    int idx = prts$lowerBound(ids, low);
                    while (idx < ids.length) {
                        long sectionKey = ids[idx];
                        if (sectionKey >= highExclusive) {
                            break;
                        }
                        int y = SectionPos.y(sectionKey);
                        int z = SectionPos.z(sectionKey);
                        if (y >= secMinY && y <= secMaxY && z >= secMinZ && z <= secMaxZ) {
                            EntitySection<T> section = aligned ? secs[idx] : this.prts$sections.get(sectionKey);
                            if (section != null && !section.isEmpty() && section.getStatus().isAccessible()) {
                                EntityAccess[] collidables = ((EntityCollisionIndex.SectionBridge) section)
                                    .prts$collidableEntities();
                                if (collidables.length != 0) {
                                    builder = EntityCollisionIndex.collectFromArray(
                                        collidables, minX, minY, minZ, maxX, maxY, maxZ, entity, builder);
                                }
                            }
                        }
                        idx++;
                    }
                }
            }
        }
        builder = EntityCollisionIndex.collectFromParts(
            partEntities, minX, minY, minZ, maxX, maxY, maxZ, entity, builder);
        return builder == null ? List.of() : builder.build();
    }

    @Override
    public boolean prts$hasItemEntitiesInBox(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {
        int secMinX = SectionPos.posToSectionCoord(minX - 2.0D);
        int secMinY = SectionPos.posToSectionCoord(minY - 2.0D);
        int secMinZ = SectionPos.posToSectionCoord(minZ - 2.0D);
        int secMaxX = SectionPos.posToSectionCoord(maxX + 2.0D);
        int secMaxY = SectionPos.posToSectionCoord(maxY + 2.0D);
        int secMaxZ = SectionPos.posToSectionCoord(maxZ + 2.0D);
        for (int x = secMinX; x <= secMaxX; x++) {
            for (int z = secMinZ; z <= secMaxZ; z++) {
                ConcurrentLongObjectMap.SectionBucket<EntitySection<T>> bucket =
                    this.prts$chunkBuckets.get(ChunkPos.asLong(x, z));
                if (bucket == null) {
                    continue;
                }
                int[] ys = bucket.ys();
                EntitySection<T>[] chunkArr = bucket.sections();
                for (int i = 0; i < ys.length; i++) {
                    int y = ys[i];
                    if (y < secMinY || y > secMaxY) {
                        continue;
                    }
                    EntitySection<T> section = chunkArr[i];
                    if (section != null && section.getStatus().isAccessible()
                        && ((EntityCollisionIndex.SectionBridge) section).prts$itemEntityCount() > 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
