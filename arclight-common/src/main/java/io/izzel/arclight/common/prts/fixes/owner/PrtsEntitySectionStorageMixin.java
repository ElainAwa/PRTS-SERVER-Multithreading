/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/** Lock-free EntitySectionStorage reads backed by a ConcurrentHashMap and volatile sorted ID array synced on section mutations. */
@Mixin(EntitySectionStorage.class)
public abstract class PrtsEntitySectionStorageMixin<T extends EntityAccess> {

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
    private final ConcurrentHashMap<Long, EntitySection<T>> prts$sections =
        new ConcurrentHashMap<>();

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

    /** @author PRTS @reason Lock-free range scan over the volatile sorted section snapshot. */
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
        long spanY = (long) maxY - minY + 1L;
        long spanZ = (long) maxZ - minZ + 1L;
        if (spanX > 0L && spanY > 0L && spanZ > 0L && spanX * spanY * spanZ <= 64L) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = minY; y <= maxY; y++) {
                        EntitySection<T> section = this.prts$sections.get(SectionPos.asLong(x, y, z));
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

    /** @author PRTS @reason Lock-free chunk section stream over the volatile sorted snapshot. */
    @Overwrite
    public LongStream getExistingSectionPositionsInChunk(long chunkKey) {
        int x = ChunkPos.getX(chunkKey);
        int z = ChunkPos.getZ(chunkKey);
        long low = SectionPos.asLong(x, 0, z);
        long highExclusive = SectionPos.asLong(x, -1, z) + 1L;
        this.prts$ensureSorted();
        long[] ids = this.prts$sortedIds;
        int start = prts$lowerBound(ids, low);
        int end = start;
        while (end < ids.length && ids[end] < highExclusive) {
            end++;
        }
        if (start == end) {
            return LongStream.empty();
        }
        return Arrays.stream(ids, start, end);
    }

    /** @author PRTS @reason Lock-free section lookup via ConcurrentHashMap. */
    @Overwrite
    public Stream<EntitySection<T>> getExistingSectionsInChunk(long chunkKey) {
        return this.getExistingSectionPositionsInChunk(chunkKey)
            .mapToObj(this.prts$sections::get)
            .filter(Objects::nonNull);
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
            this.prts$dirty = true;
            return created;
        }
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
        if (this.sectionIds.remove(sectionKey)) {
            this.prts$dirty = true;
        }
    }

    /** @author PRTS @reason Read count lock-free from ConcurrentHashMap. */
    @Overwrite
    public int count() {
        return this.prts$sections.size();
    }
}
