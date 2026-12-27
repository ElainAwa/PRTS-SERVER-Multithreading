/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** Thread-safe per-building inverted item index and epoch-validated count cache for MineColonies
 * warehouses and buildings, updated incrementally from TileEntityRack lifecycle hooks. */
public final class PrtsWarehouseItemIndex {

    private static final String ENABLED_PROP = "arclight.prts.minecoloniesWarehouseIndex";
    public static final Item[] EMPTY_ITEMS = new Item[0];
    private static final Object[] EMPTY_KEYS = new Object[0];
    private static final int MAX_COUNT_CACHE_ENTRIES = 512;

    private static final ConcurrentHashMap<String, WorldRegistry> WORLDS = new ConcurrentHashMap<>();

    private PrtsWarehouseItemIndex() {
    }

    /** Returns true unless disabled via {@code -Darclight.prts.minecoloniesWarehouseIndex=false}. */
    public static boolean isEnabled() {
        return !"false".equalsIgnoreCase(System.getProperty(ENABLED_PROP));
    }

    /** Bridge implemented by TileEntityRack to expose monotonic version and distinct contained items. */
    public interface RackIndexBridge {

        long prts$rackVersion();

        Object[] prts$distinctItemKeys();

        void prts$onLevelAttached(Level level);

        default boolean prts$isIndexTracked() {
            return true;
        }
    }

    /** Abstraction resolving a container position for unit-testable container synchronization. */
    public interface ContainerResolver {

        boolean isLoaded(BlockPos pos);

        Object getContainerAt(BlockPos pos);
    }

    /** Exact cache key preserving MineColonies ItemStorage match flags to avoid asymmetric equality collisions. */
    public static final class StorageCacheKey {

        private final Object storage;
        private final boolean ignoreDamage;
        private final boolean ignoreNbt;
        private final int hash;

        public StorageCacheKey(Object storage, boolean ignoreDamage, boolean ignoreNbt) {
            this.storage = storage;
            this.ignoreDamage = ignoreDamage;
            this.ignoreNbt = ignoreNbt;
            int h = storage.hashCode();
            h = 31 * h + (ignoreDamage ? 1231 : 1237);
            h = 31 * h + (ignoreNbt ? 1231 : 1237);
            this.hash = h;
        }

        @Override
        public int hashCode() {
            return this.hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof StorageCacheKey other)) {
                return false;
            }
            return this.ignoreDamage == other.ignoreDamage
                && this.ignoreNbt == other.ignoreNbt
                && Objects.equals(this.storage, other.storage);
        }
    }

    /** Result of resolving a building index for a synced query or count-cache lookup. */
    public static final class BuildingSnapshot {

        private final BuildingIndex index;
        private final long epoch;
        private final boolean fullyTracked;

        BuildingSnapshot(BuildingIndex index, long epoch, boolean fullyTracked) {
            this.index = index;
            this.epoch = epoch;
            this.fullyTracked = fullyTracked;
        }

        public long epoch() {
            return this.epoch;
        }

        public boolean fullyTracked() {
            return this.fullyTracked;
        }

        public List<BlockPos> candidatesForItem(Object itemKey) {
            return this.index.candidatesForItem(itemKey);
        }

        public Integer getCachedCount(StorageCacheKey key) {
            return this.index.getCachedCount(this.epoch, key);
        }

        public void putCachedCount(StorageCacheKey key, int count) {
            this.index.putCachedCount(this.epoch, key, count);
        }
    }

    /** Clears all cached building indexes for an unloaded dimension. */
    public static void clearWorld(String worldId) {
        if (worldId != null) {
            WORLDS.remove(worldId);
        }
    }

    /** Clears all worlds (used by unit tests). */
    public static void clearAll() {
        WORLDS.clear();
    }

    /** Notifies registered owning buildings that a rack's content changed or became level-attached. */
    public static void onRackContentUpdated(Level level, BlockPos pos, long version, Object[] distinctItemKeys) {
        if (level == null || level.isClientSide || pos == null) {
            return;
        }
        onRackContentUpdated(worldId(level), pos, version, distinctItemKeys);
    }

    /** Dimension-keyed overload for unit testing and direct runtime dispatch. */
    public static void onRackContentUpdated(String worldId, BlockPos pos, long version, Object[] distinctItemKeys) {
        if (worldId == null || pos == null) {
            return;
        }
        WorldRegistry reg = WORLDS.get(worldId);
        if (reg == null) {
            return;
        }
        CopyOnWriteArrayList<BuildingIndex> owners = reg.ownersByRackPos.get(pos.asLong());
        if (owners == null || owners.isEmpty()) {
            reg.unassignedRackGen.incrementAndGet();
            return;
        }
        Object[] items = distinctItemKeys != null ? distinctItemKeys : EMPTY_KEYS;
        for (int i = 0, n = owners.size(); i < n; i++) {
            owners.get(i).updateRack(pos, version, items);
        }
    }

    /** Notifies registered owning buildings that a rack's metadata/capacity changed without scanning slots. */
    public static void onRackVersionBumped(Level level, BlockPos pos, long version) {
        if (level == null || level.isClientSide || pos == null) {
            return;
        }
        onRackVersionBumped(worldId(level), pos, version);
    }

    /** Dimension-keyed overload for rack metadata invalidation. */
    public static void onRackVersionBumped(String worldId, BlockPos pos, long version) {
        if (worldId == null || pos == null) {
            return;
        }
        WorldRegistry reg = WORLDS.get(worldId);
        if (reg == null) {
            return;
        }
        CopyOnWriteArrayList<BuildingIndex> owners = reg.ownersByRackPos.get(pos.asLong());
        if (owners == null || owners.isEmpty()) {
            reg.unassignedRackGen.incrementAndGet();
            return;
        }
        for (int i = 0, n = owners.size(); i < n; i++) {
            owners.get(i).bumpEpoch(pos, version);
        }
    }

    /** Marks a rack untracked after a fallback content update so owning buildings scan it natively. */
    public static void onRackUntracked(Level level, BlockPos pos, long version) {
        if (level == null || level.isClientSide || pos == null) {
            return;
        }
        onRackUntracked(worldId(level), pos, version);
    }

    /** Dimension-keyed overload marking a rack untracked for fallback scanning. */
    public static void onRackUntracked(String worldId, BlockPos pos, long version) {
        if (worldId == null || pos == null) {
            return;
        }
        WorldRegistry reg = WORLDS.get(worldId);
        if (reg == null) {
            return;
        }
        CopyOnWriteArrayList<BuildingIndex> owners = reg.ownersByRackPos.get(pos.asLong());
        if (owners == null || owners.isEmpty()) {
            reg.unassignedRackGen.incrementAndGet();
            return;
        }
        for (int i = 0, n = owners.size(); i < n; i++) {
            owners.get(i).markRackUntracked(pos, version);
        }
    }

    /** Removes an unloaded or broken rack from all owning building indexes and invalidates count caches. */
    public static void onRackRemoved(Level level, BlockPos pos, long version) {
        if (level == null || level.isClientSide || pos == null) {
            return;
        }
        onRackRemoved(worldId(level), pos, version);
    }

    /** Dimension-keyed overload for rack unload/removal. */
    public static void onRackRemoved(String worldId, BlockPos pos, long version) {
        if (worldId == null || pos == null) {
            return;
        }
        WorldRegistry reg = WORLDS.get(worldId);
        if (reg == null) {
            return;
        }
        CopyOnWriteArrayList<BuildingIndex> owners = reg.ownersByRackPos.get(pos.asLong());
        if (owners == null || owners.isEmpty()) {
            return;
        }
        for (int i = 0, n = owners.size(); i < n; i++) {
            owners.get(i).removeRack(pos, version);
        }
    }

    /** Returns the narrowed candidate container positions containing {@code item} for a warehouse/building. */
    public static List<BlockPos> candidatesForItem(Level level, BlockPos buildingPos,
                                                   List<BlockPos> containers, Item item) {
        if (level == null || level.isClientSide || buildingPos == null
            || containers == null || containers.isEmpty() || item == null) {
            return containers;
        }
        BuildingSnapshot snap = resolveBuilding(
            worldId(level), buildingPos, containers, levelResolver(level));
        return snap.candidatesForItem(item);
    }

    /** Resolves and synchronizes a building index for warehouse lookup or cached count queries. */
    public static BuildingSnapshot resolveBuilding(Level level, BlockPos buildingPos, List<BlockPos> containers) {
        if (level == null || level.isClientSide || buildingPos == null || containers == null) {
            return null;
        }
        return resolveBuilding(worldId(level), buildingPos, containers, levelResolver(level));
    }

    /** Dimension-keyed resolver usable directly from headless unit tests. */
    public static BuildingSnapshot resolveBuilding(String worldId, BlockPos buildingPos,
                                                   List<BlockPos> containers, ContainerResolver resolver) {
        WorldRegistry reg = WORLDS.computeIfAbsent(worldId, ignored -> new WorldRegistry());
        BuildingIndex idx = reg.buildingsByPos.computeIfAbsent(buildingPos.asLong(), ignored -> new BuildingIndex());
        long unassignedGen = reg.unassignedRackGen.get();
        if (!idx.isContainerListCurrent(containers, unassignedGen)) {
            idx.syncContainers(containers, resolver, reg, unassignedGen);
        }
        return idx.snapshot();
    }

    private static String worldId(Level level) {
        return level.dimension().location().toString();
    }

    private static ContainerResolver levelResolver(Level level) {
        return new ContainerResolver() {
            @Override
            public boolean isLoaded(BlockPos pos) {
                return level.isLoaded(pos);
            }

            @Override
            public Object getContainerAt(BlockPos pos) {
                BlockEntity be = level.getBlockEntity(pos);
                return (be != null && !be.isRemoved()) ? be : null;
            }
        };
    }

    private static final class WorldRegistry {
        final ConcurrentHashMap<Long, BuildingIndex> buildingsByPos = new ConcurrentHashMap<>();
        final ConcurrentHashMap<Long, CopyOnWriteArrayList<BuildingIndex>> ownersByRackPos = new ConcurrentHashMap<>();
        final AtomicLong unassignedRackGen = new AtomicLong(0L);

        void bindRack(long rackPosLong, BuildingIndex owner) {
            CopyOnWriteArrayList<BuildingIndex> list =
                this.ownersByRackPos.computeIfAbsent(rackPosLong, ignored -> new CopyOnWriteArrayList<>());
            if (!list.contains(owner)) {
                list.addIfAbsent(owner);
            }
        }

        void unbindRack(long rackPosLong, BuildingIndex owner) {
            CopyOnWriteArrayList<BuildingIndex> list = this.ownersByRackPos.get(rackPosLong);
            if (list != null) {
                list.remove(owner);
                if (list.isEmpty()) {
                    this.ownersByRackPos.remove(rackPosLong, list);
                }
            }
        }
    }

    private static final class BuildingIndex {

        private final Object lock = new Object();
        private final ConcurrentHashMap<Object, List<BlockPos>> itemSnapshots = new ConcurrentHashMap<>();
        private final HashMap<Object, LinkedHashSet<BlockPos>> mutableBuckets = new HashMap<>();
        private final HashMap<Long, Object[]> rackItemsByPos = new HashMap<>();
        private final HashMap<Long, Long> rackVersionByPos = new HashMap<>();
        private final HashMap<Long, BlockPos> registeredRacks = new HashMap<>();
        private final AtomicLong buildingEpoch = new AtomicLong(1L);

        private volatile boolean seeded;
        private volatile int lastContainerCount = -1;
        private volatile long lastContainerXor = Long.MIN_VALUE;
        private volatile long lastContainerSum = Long.MIN_VALUE;
        private volatile long lastUnassignedGen = -1L;
        private volatile List<BlockPos> untrackedFallback = List.of();

        private volatile long countCacheEpoch = -1L;
        private final ConcurrentHashMap<StorageCacheKey, Integer> countCache = new ConcurrentHashMap<>();

        boolean isContainerListCurrent(List<BlockPos> containers, long unassignedGen) {
            if (!this.seeded || this.lastUnassignedGen != unassignedGen) {
                return false;
            }
            int size = containers.size();
            if (size != this.lastContainerCount) {
                return false;
            }
            if (size == 0) {
                return true;
            }
            long xor = 0L;
            long sum = 0L;
            for (int i = 0; i < size; i++) {
                BlockPos pos = containers.get(i);
                long packed = pos == null ? 0L : pos.asLong();
                long mixed = mixPos(packed);
                xor ^= mixed;
                sum += mixed;
            }
            return xor == this.lastContainerXor && sum == this.lastContainerSum;
        }

        private static long mixPos(long packed) {
            long x = packed + 0x9E3779B97F4A7C15L;
            x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
            x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
            return x ^ (x >>> 31);
        }

        void syncContainers(List<BlockPos> containers, ContainerResolver resolver,
                            WorldRegistry reg, long unassignedGen) {
            int size = containers.size();
            List<BlockPos> snapshot = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                BlockPos pos = containers.get(i);
                if (pos != null) {
                    snapshot.add(pos.immutable());
                }
            }
            // Resolve loaded containers outside the index lock to avoid calling Level under a leaf lock.
            int count = snapshot.size();
            RackIndexBridge[] resolvedRacks = new RackIndexBridge[count];
            long[] resolvedVersions = new long[count];
            Object[][] resolvedItems = new Object[count][];
            boolean[] loaded = new boolean[count];
            List<BlockPos> untracked = null;
            for (int i = 0; i < count; i++) {
                BlockPos pos = snapshot.get(i);
                if (!resolver.isLoaded(pos)) {
                    continue;
                }
                loaded[i] = true;
                Object container = resolver.getContainerAt(pos);
                if (container instanceof RackIndexBridge rack && rack.prts$isIndexTracked()) {
                    resolvedRacks[i] = rack;
                    resolvedVersions[i] = rack.prts$rackVersion();
                    resolvedItems[i] = rack.prts$distinctItemKeys();
                } else if (container != null) {
                    if (untracked == null) {
                        untracked = new ArrayList<>(2);
                    }
                    untracked.add(pos);
                }
            }
            List<Long> toUnbind = null;
            synchronized (this.lock) {
                HashMap<Long, BlockPos> nextRegistered = new HashMap<>(Math.max(4, count * 2));
                for (int i = 0; i < count; i++) {
                    BlockPos pos = snapshot.get(i);
                    long key = pos.asLong();
                    nextRegistered.put(key, pos);
                    if (!this.registeredRacks.containsKey(key)) {
                        reg.bindRack(key, this);
                    }
                    if (loaded[i] && resolvedRacks[i] != null) {
                        applyRackItemsLocked(pos, key, resolvedVersions[i],
                            resolvedItems[i] != null ? resolvedItems[i] : EMPTY_KEYS);
                    } else if (!loaded[i]) {
                        removeRackItemsLocked(pos, key);
                    }
                }
                for (var entry : this.registeredRacks.entrySet()) {
                    long oldKey = entry.getKey();
                    if (!nextRegistered.containsKey(oldKey)) {
                        removeRackItemsLocked(entry.getValue(), oldKey);
                        this.rackVersionByPos.remove(oldKey);
                        if (toUnbind == null) {
                            toUnbind = new ArrayList<>(4);
                        }
                        toUnbind.add(oldKey);
                    }
                }
                this.registeredRacks.clear();
                this.registeredRacks.putAll(nextRegistered);
                this.untrackedFallback = untracked == null ? List.of() : List.copyOf(untracked);
                long xor = 0L;
                long sum = 0L;
                for (int i = 0; i < size; i++) {
                    BlockPos pos = containers.get(i);
                    long mixed = mixPos(pos == null ? 0L : pos.asLong());
                    xor ^= mixed;
                    sum += mixed;
                }
                this.lastContainerCount = size;
                this.lastContainerXor = xor;
                this.lastContainerSum = sum;
                this.lastUnassignedGen = unassignedGen;
                this.seeded = true;
                this.buildingEpoch.incrementAndGet();
            }
            if (toUnbind != null) {
                for (int i = 0, n = toUnbind.size(); i < n; i++) {
                    reg.unbindRack(toUnbind.get(i), this);
                }
            }
        }

        void updateRack(BlockPos pos, long version, Object[] newItems) {
            long key = pos.asLong();
            BlockPos immutablePos = pos.immutable();
            synchronized (this.lock) {
                if (!this.registeredRacks.containsKey(key)) {
                    return;
                }
                Long prevVer = this.rackVersionByPos.get(key);
                if (prevVer == null || version >= prevVer.longValue()) {
                    applyRackItemsLocked(immutablePos, key, version, newItems);
                    removeUntrackedFallbackLocked(immutablePos);
                }
                this.buildingEpoch.incrementAndGet();
            }
        }

        void markRackUntracked(BlockPos pos, long version) {
            long key = pos.asLong();
            BlockPos immutablePos = pos.immutable();
            synchronized (this.lock) {
                if (!this.registeredRacks.containsKey(key)) {
                    return;
                }
                Long prevVer = this.rackVersionByPos.get(key);
                if (prevVer == null || version >= prevVer.longValue()) {
                    removeRackItemsLocked(immutablePos, key);
                    this.rackVersionByPos.put(key, version);
                    addUntrackedFallbackLocked(immutablePos);
                }
                this.buildingEpoch.incrementAndGet();
            }
        }

        private void addUntrackedFallbackLocked(BlockPos pos) {
            List<BlockPos> current = this.untrackedFallback;
            if (current.contains(pos)) {
                return;
            }
            ArrayList<BlockPos> next = new ArrayList<>(current.size() + 1);
            next.addAll(current);
            next.add(pos);
            this.untrackedFallback = List.copyOf(next);
        }

        private void removeUntrackedFallbackLocked(BlockPos pos) {
            List<BlockPos> current = this.untrackedFallback;
            if (current.isEmpty() || !current.contains(pos)) {
                return;
            }
            ArrayList<BlockPos> next = new ArrayList<>(current.size());
            for (int i = 0, n = current.size(); i < n; i++) {
                BlockPos existing = current.get(i);
                if (!pos.equals(existing)) {
                    next.add(existing);
                }
            }
            this.untrackedFallback = next.isEmpty() ? List.of() : List.copyOf(next);
        }

        void bumpEpoch(BlockPos pos, long version) {
            long key = pos.asLong();
            synchronized (this.lock) {
                if (!this.registeredRacks.containsKey(key)) {
                    return;
                }
                Long prevVer = this.rackVersionByPos.get(key);
                if (prevVer == null || version > prevVer.longValue()) {
                    this.rackVersionByPos.put(key, version);
                }
                this.buildingEpoch.incrementAndGet();
            }
        }

        void removeRack(BlockPos pos, long version) {
            long key = pos.asLong();
            BlockPos immutablePos = pos.immutable();
            synchronized (this.lock) {
                if (!this.registeredRacks.containsKey(key)) {
                    return;
                }
                Long prevVer = this.rackVersionByPos.get(key);
                if (prevVer == null || version >= prevVer.longValue()) {
                    removeRackItemsLocked(immutablePos, key);
                    this.rackVersionByPos.put(key, version);
                }
                this.buildingEpoch.incrementAndGet();
            }
        }

        BuildingSnapshot snapshot() {
            return new BuildingSnapshot(this, this.buildingEpoch.get(), this.untrackedFallback.isEmpty());
        }

        List<BlockPos> candidatesForItem(Object itemKey) {
            List<BlockPos> bucket = this.itemSnapshots.get(itemKey);
            List<BlockPos> fallback = this.untrackedFallback;
            if (fallback.isEmpty()) {
                return bucket != null ? bucket : List.of();
            }
            if (bucket == null || bucket.isEmpty()) {
                return fallback;
            }
            ArrayList<BlockPos> merged = new ArrayList<>(bucket.size() + fallback.size());
            merged.addAll(bucket);
            merged.addAll(fallback);
            return merged;
        }

        Integer getCachedCount(long epoch, StorageCacheKey key) {
            if (this.countCacheEpoch != epoch) {
                return null;
            }
            return this.countCache.get(key);
        }

        void putCachedCount(long epoch, StorageCacheKey key, int count) {
            if (this.buildingEpoch.get() != epoch) {
                return;
            }
            if (this.countCacheEpoch != epoch) {
                synchronized (this.countCache) {
                    if (this.buildingEpoch.get() != epoch) {
                        return;
                    }
                    if (this.countCacheEpoch != epoch) {
                        this.countCache.clear();
                        this.countCacheEpoch = epoch;
                    }
                }
            }
            if (this.countCache.size() < MAX_COUNT_CACHE_ENTRIES && this.buildingEpoch.get() == epoch) {
                this.countCache.put(key, count);
            }
        }

        private void applyRackItemsLocked(BlockPos pos, long posKey, long version, Object[] nextItems) {
            this.rackVersionByPos.put(posKey, version);
            Object[] prevItems = this.rackItemsByPos.get(posKey);
            if (prevItems != null) {
                for (int i = 0; i < prevItems.length; i++) {
                    Object oldItem = prevItems[i];
                    if (oldItem != null && !containsItem(nextItems, oldItem)) {
                        removePosFromBucketLocked(oldItem, pos);
                    }
                }
            }
            for (int i = 0; i < nextItems.length; i++) {
                Object newItem = nextItems[i];
                if (newItem != null && (prevItems == null || !containsItem(prevItems, newItem))) {
                    addPosToBucketLocked(newItem, pos);
                }
            }
            if (nextItems.length == 0) {
                this.rackItemsByPos.remove(posKey);
            } else {
                this.rackItemsByPos.put(posKey, nextItems);
            }
        }

        private void removeRackItemsLocked(BlockPos pos, long posKey) {
            Object[] prevItems = this.rackItemsByPos.remove(posKey);
            if (prevItems == null) {
                return;
            }
            for (int i = 0; i < prevItems.length; i++) {
                Object oldItem = prevItems[i];
                if (oldItem != null) {
                    removePosFromBucketLocked(oldItem, pos);
                }
            }
        }

        private void addPosToBucketLocked(Object itemKey, BlockPos pos) {
            LinkedHashSet<BlockPos> set = this.mutableBuckets.computeIfAbsent(itemKey, ignored -> new LinkedHashSet<>(4));
            if (set.add(pos)) {
                this.itemSnapshots.put(itemKey, List.copyOf(set));
            }
        }

        private void removePosFromBucketLocked(Object itemKey, BlockPos pos) {
            LinkedHashSet<BlockPos> set = this.mutableBuckets.get(itemKey);
            if (set == null || !set.remove(pos)) {
                return;
            }
            if (set.isEmpty()) {
                this.mutableBuckets.remove(itemKey);
                this.itemSnapshots.remove(itemKey);
            } else {
                this.itemSnapshots.put(itemKey, List.copyOf(set));
            }
        }

        private static boolean containsItem(Object[] items, Object target) {
            for (int i = 0; i < items.length; i++) {
                if (items[i] == target || Objects.equals(items[i], target)) {
                    return true;
                }
            }
            return false;
        }
    }
}
