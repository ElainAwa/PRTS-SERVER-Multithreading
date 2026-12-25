/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.bridge.core.world.level.entity.PersistentEntitySectionManagerBridge;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Tick-scoped read-only per-section living-entity slice built directly from each single
 * EntitySection COW snapshot so dense villager settlements avoid 18x neighbor amplification
 * and O(k^2) redundant scans while preserving exact vanilla predicates and sorting. */
public final class MacroRegionEntitySlice {

    private static final LivingEntity[] EMPTY_LIVING = new LivingEntity[0];
    private static final SectionSlice EMPTY_SLICE = new SectionSlice(EMPTY_LIVING, EMPTY_LIVING, EMPTY_LIVING);

    /** Immutable per-section snapshot of alive living entities classified by villager sensor role. */
    public static final class SectionSlice {
        public final LivingEntity[] allLiving;
        public final LivingEntity[] hostiles;
        public final LivingEntity[] golems;

        public SectionSlice(LivingEntity[] allLiving, LivingEntity[] hostiles, LivingEntity[] golems) {
            this.allLiving = allLiving;
            this.hostiles = hostiles;
            this.golems = golems;
        }
    }

    private static final class WorldCache {
        final AtomicLong lastGameTime = new AtomicLong(Long.MIN_VALUE);
        volatile ConcurrentLongObjectMap<SectionSlice> sections = new ConcurrentLongObjectMap<>();

        void rotateIfNeeded(long gameTime) {
            long prev = this.lastGameTime.get();
            if (prev != gameTime && this.lastGameTime.compareAndSet(prev, gameTime)) {
                this.sections = new ConcurrentLongObjectMap<>();
            }
        }
    }

    private static final class HostileTable {
        static final Map<EntityType<?>, Float> DISTANCES = build();

        private static Map<EntityType<?>, Float> build() {
            IdentityHashMap<EntityType<?>, Float> map = new IdentityHashMap<>(16);
            map.put(EntityType.DROWNED, 8.0F);
            map.put(EntityType.EVOKER, 12.0F);
            map.put(EntityType.HUSK, 8.0F);
            map.put(EntityType.ILLUSIONER, 12.0F);
            map.put(EntityType.PILLAGER, 15.0F);
            map.put(EntityType.RAVAGER, 12.0F);
            map.put(EntityType.VEX, 8.0F);
            map.put(EntityType.VINDICATOR, 10.0F);
            map.put(EntityType.ZOGLIN, 10.0F);
            map.put(EntityType.ZOMBIE, 8.0F);
            map.put(EntityType.ZOMBIE_VILLAGER, 8.0F);
            return map;
        }
    }

    private static final ConcurrentHashMap<String, WorldCache> WORLDS = new ConcurrentHashMap<>();

    private MacroRegionEntitySlice() {
    }

    /** Returns the acceptable hostile distance for a villager sensor, or -1 if non-hostile. */
    public static float villagerHostileDistance(EntityType<?> type) {
        Float dist = HostileTable.DISTANCES.get(type);
        return dist == null ? -1.0F : dist.floatValue();
    }

    /** Invalidates one cached section bucket after an entity enters, exits, or is removed. */
    public static void invalidateSection(ServerLevel level, long sectionKey) {
        if (level == null) {
            return;
        }
        WorldCache cache = WORLDS.get(level.dimension().location().toString());
        if (cache != null) {
            cache.sections.remove(sectionKey);
        }
    }

    /** Clears all cached section slices for one world on unload or test reset. */
    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
        }
    }

    /** Clears all world caches (for tests). */
    public static void clearAll() {
        WORLDS.clear();
    }

    /** Classifies a raw list of living entities into an immutable SectionSlice. */
    public static SectionSlice classify(List<LivingEntity> raw, boolean includeTypes) {
        if (raw == null || raw.isEmpty()) {
            return EMPTY_SLICE;
        }
        int n = raw.size();
        LivingEntity[] all = new LivingEntity[n];
        int allCount = 0;
        List<LivingEntity> hostiles = null;
        List<LivingEntity> golems = null;
        for (int i = 0; i < n; i++) {
            LivingEntity e = raw.get(i);
            if (e == null || !e.isAlive()) {
                continue;
            }
            all[allCount++] = e;
            if (includeTypes) {
                EntityType<?> type = e.getType();
                if (HostileTable.DISTANCES.containsKey(type)) {
                    if (hostiles == null) {
                        hostiles = new ArrayList<>(4);
                    }
                    hostiles.add(e);
                } else if (type == EntityType.IRON_GOLEM) {
                    if (golems == null) {
                        golems = new ArrayList<>(2);
                    }
                    golems.add(e);
                }
            }
        }
        if (allCount == 0) {
            return EMPTY_SLICE;
        }
        LivingEntity[] trimmedAll = allCount == n ? all : Arrays.copyOf(all, allCount);
        LivingEntity[] hArr = hostiles == null ? EMPTY_LIVING : hostiles.toArray(EMPTY_LIVING);
        LivingEntity[] gArr = golems == null ? EMPTY_LIVING : golems.toArray(EMPTY_LIVING);
        return new SectionSlice(trimmedAll, hArr, gArr);
    }

    /** Classifies one single EntitySection COW array directly without neighbor amplification. */
    public static SectionSlice classifySectionArray(EntityAccess[] snap, boolean includeTypes) {
        if (snap == null || snap.length == 0) {
            return EMPTY_SLICE;
        }
        LivingEntity[] all = null;
        int allCount = 0;
        List<LivingEntity> hostiles = null;
        List<LivingEntity> golems = null;
        for (int i = 0; i < snap.length; i++) {
            EntityAccess ea = snap[i];
            if (!(ea instanceof LivingEntity e) || !e.isAlive()) {
                continue;
            }
            if (all == null) {
                all = new LivingEntity[snap.length];
            }
            all[allCount++] = e;
            if (includeTypes) {
                EntityType<?> type = e.getType();
                if (HostileTable.DISTANCES.containsKey(type)) {
                    if (hostiles == null) {
                        hostiles = new ArrayList<>(4);
                    }
                    hostiles.add(e);
                } else if (type == EntityType.IRON_GOLEM) {
                    if (golems == null) {
                        golems = new ArrayList<>(2);
                    }
                    golems.add(e);
                }
            }
        }
        if (allCount == 0) {
            return EMPTY_SLICE;
        }
        LivingEntity[] trimmedAll = allCount == all.length ? all : Arrays.copyOf(all, allCount);
        LivingEntity[] hArr = hostiles == null ? EMPTY_LIVING : hostiles.toArray(EMPTY_LIVING);
        LivingEntity[] gArr = golems == null ? EMPTY_LIVING : golems.toArray(EMPTY_LIVING);
        return new SectionSlice(trimmedAll, hArr, gArr);
    }

    private static EntitySectionStorage<? extends EntityAccess> sectionStorageOf(ServerLevel level) {
        if ((Object) level.entityManager instanceof PersistentEntitySectionManagerBridge bridge) {
            return bridge.getSectionStorage();
        }
        return null;
    }

    private static SectionSlice getOrBuildSection(WorldCache cache,
                                                  EntitySectionStorage<? extends EntityAccess> storage,
                                                  int sx, int sy, int sz) {
        long key = SectionPos.asLong(sx, sy, sz);
        ConcurrentLongObjectMap<SectionSlice> map = cache.sections;
        SectionSlice existing = map.get(key);
        if (existing != null) {
            return existing;
        }
        EntitySection<? extends EntityAccess> section = storage.getSection(key);
        if (section == null || section.isEmpty() || !section.getStatus().isAccessible()) {
            map.put(key, EMPTY_SLICE);
            return EMPTY_SLICE;
        }
        SectionSlice built;
        if ((Object) section instanceof EntityCollisionIndex.SectionBridge sb) {
            built = classifySectionArray(sb.prts$allEntities(), true);
        } else {
            List<LivingEntity> raw = new ArrayList<>(section.size());
            section.getEntities().forEach(ea -> {
                if (ea instanceof LivingEntity le && le.isAlive()) {
                    raw.add(le);
                }
            });
            built = classify(raw, true);
        }
        map.put(key, built);
        return built;
    }

    private static WorldCache worldCache(ServerLevel level) {
        String worldId = level.dimension().location().toString();
        WorldCache cache = WORLDS.computeIfAbsent(worldId, ignored -> new WorldCache());
        cache.rotateIfNeeded(level.getGameTime());
        return cache;
    }

    /** Executes NearestLivingEntitySensor query using cached single-section COW slices with exact
     * vanilla EntitySectionStorage [-2,-4,-2]..[+2,0,+2] bounds, AABB check, and distance sort. */
    public static List<LivingEntity> queryNearestLiving(ServerLevel level, LivingEntity self,
                                                        int radiusXZ, int radiusY) {
        AABB aabb = self.getBoundingBox().inflate(radiusXZ, radiusY, radiusXZ);
        EntitySectionStorage<? extends EntityAccess> storage = sectionStorageOf(level);
        if (storage == null) {
            List<LivingEntity> fallback = level.getEntitiesOfClass(
                LivingEntity.class, aabb, e -> e != self && e.isAlive());
            fallback.sort(Comparator.comparingDouble(self::distanceToSqr));
            return fallback;
        }
        WorldCache cache = worldCache(level);
        int minSx = SectionPos.posToSectionCoord(aabb.minX - 2.0D);
        int maxSx = SectionPos.posToSectionCoord(aabb.maxX + 2.0D);
        int minSy = SectionPos.posToSectionCoord(aabb.minY - 4.0D);
        int maxSy = SectionPos.posToSectionCoord(aabb.maxY);
        int minSz = SectionPos.posToSectionCoord(aabb.minZ - 2.0D);
        int maxSz = SectionPos.posToSectionCoord(aabb.maxZ + 2.0D);
        List<LivingEntity> out = new ArrayList<>(16);
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    SectionSlice slice = getOrBuildSection(cache, storage, sx, sy, sz);
                    LivingEntity[] arr = slice.allLiving;
                    for (int i = 0; i < arr.length; i++) {
                        LivingEntity other = arr[i];
                        if (other != self && other.isAlive() && other.getBoundingBox().intersects(aabb)) {
                            out.add(other);
                        }
                    }
                }
            }
        }
        out.sort(Comparator.comparingDouble(self::distanceToSqr));
        return out;
    }

    /** Collects only hostile candidates within radius blocks of {@code self} using cached hostile slices. */
    public static List<LivingEntity> queryNearbyVillagerHostiles(ServerLevel level, LivingEntity self,
                                                                 int radiusXZ, int radiusY) {
        AABB aabb = self.getBoundingBox().inflate(radiusXZ, radiusY, radiusXZ);
        EntitySectionStorage<? extends EntityAccess> storage = sectionStorageOf(level);
        if (storage == null) {
            return List.of();
        }
        WorldCache cache = worldCache(level);
        int minSx = SectionPos.posToSectionCoord(aabb.minX - 2.0D);
        int maxSx = SectionPos.posToSectionCoord(aabb.maxX + 2.0D);
        int minSy = SectionPos.posToSectionCoord(aabb.minY - 4.0D);
        int maxSy = SectionPos.posToSectionCoord(aabb.maxY);
        int minSz = SectionPos.posToSectionCoord(aabb.minZ - 2.0D);
        int maxSz = SectionPos.posToSectionCoord(aabb.maxZ + 2.0D);
        List<LivingEntity> out = null;
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    SectionSlice slice = getOrBuildSection(cache, storage, sx, sy, sz);
                    LivingEntity[] arr = slice.hostiles;
                    if (arr.length == 0) {
                        continue;
                    }
                    for (int i = 0; i < arr.length; i++) {
                        LivingEntity h = arr[i];
                        if (h == self || !h.isAlive() || !h.getBoundingBox().intersects(aabb)) {
                            continue;
                        }
                        float maxDist = villagerHostileDistance(h.getType());
                        if (maxDist > 0.0F && h.distanceToSqr(self) <= (double) (maxDist * maxDist)) {
                            if (out == null) {
                                out = new ArrayList<>(4);
                            }
                            out.add(h);
                        }
                    }
                }
            }
        }
        return out == null ? List.of() : out;
    }

    /** Returns true if any alive iron golem exists in the cached section slices covering radius blocks. */
    public static boolean hasAnyGolemInRadius(ServerLevel level, Entity self, int radiusBlocks) {
        AABB aabb = self.getBoundingBox().inflate(radiusBlocks, radiusBlocks, radiusBlocks);
        EntitySectionStorage<? extends EntityAccess> storage = sectionStorageOf(level);
        if (storage == null) {
            return true;
        }
        WorldCache cache = worldCache(level);
        int minSx = SectionPos.posToSectionCoord(aabb.minX - 2.0D);
        int maxSx = SectionPos.posToSectionCoord(aabb.maxX + 2.0D);
        int minSy = SectionPos.posToSectionCoord(aabb.minY - 4.0D);
        int maxSy = SectionPos.posToSectionCoord(aabb.maxY);
        int minSz = SectionPos.posToSectionCoord(aabb.minZ - 2.0D);
        int maxSz = SectionPos.posToSectionCoord(aabb.maxZ + 2.0D);
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    SectionSlice slice = getOrBuildSection(cache, storage, sx, sy, sz);
                    LivingEntity[] golems = slice.golems;
                    for (int i = 0; i < golems.length; i++) {
                        LivingEntity g = golems[i];
                        if (g != self && g.isAlive()) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }
}
