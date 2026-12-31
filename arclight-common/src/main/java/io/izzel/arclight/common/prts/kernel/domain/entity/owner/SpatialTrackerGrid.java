/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Spatial 64x64-block grid backed by swap-remove flat slabs over ChunkMap tracked entities so
 * ChunkMap.move, ChunkMap.tick, nearest-player queries, and spawning checks stay O(local) with
 * zero CopyOnWrite array churn. */
public final class SpatialTrackerGrid {

    private static final int CELL_SHIFT = 6;
    private static final int CELL_SIZE = 1 << CELL_SHIFT;
    private static final int PLAYER_CELL_SHIFT = 7;
    private static final int PLAYER_CELL_SIZE = 1 << PLAYER_CELL_SHIFT;
    private static final int SECTION_TO_CELL_SHIFT = CELL_SHIFT - 4;
    private static final int NORMAL_RANGE_LIMIT = 256;
    private static final long FIBONACCI_MIX = 0x9E3779B97F4A7C15L;

    /** Compact swap-remove flat slab with lazy-published immutable snapshot arrays for wait-free
     * reads at any occupancy without eager copy amplification on high-churn write cells. */
    public static final class CompactSlab<T> {
        private static final Object[] EMPTY_SNAPSHOT = new Object[0];
        private static final int INDEX_THRESHOLD = 32;

        private final int initialCapacity;
        private Object[] data;
        private volatile int size;
        private volatile Object[] cachedSnapshot = EMPTY_SNAPSHOT;
        private Reference2IntOpenHashMap<Object> indexByRef;
        private boolean hasDuplicates;
        private boolean allIdentityEquals = true;
        private boolean retired;

        public CompactSlab(int initialCapacity) {
            this.initialCapacity = Math.max(4, initialCapacity);
            this.data = new Object[this.initialCapacity];
        }

        public boolean isEmpty() {
            return this.size == 0;
        }

        public int size() {
            return this.size;
        }

        private void appendUnchecked(T item) {
            if (this.allIdentityEquals && !EntityCollisionIndex.usesIdentityEquals(item)) {
                this.allIdentityEquals = false;
            }
            int n = this.size;
            if (n == this.data.length) {
                this.data = Arrays.copyOf(this.data, n << 1);
            }
            this.data[n] = item;
            int nextSize = n + 1;
            this.size = nextSize;
            if (this.indexByRef != null) {
                if (this.indexByRef.put(item, n) >= 0) {
                    this.hasDuplicates = true;
                }
            } else if (nextSize > INDEX_THRESHOLD) {
                Reference2IntOpenHashMap<Object> map = new Reference2IntOpenHashMap<>(nextSize << 1);
                map.defaultReturnValue(-1);
                Object[] arr = this.data;
                for (int i = 0; i < nextSize; i++) {
                    if (map.put(arr[i], i) >= 0) {
                        this.hasDuplicates = true;
                    }
                }
                this.indexByRef = map;
            }
            this.cachedSnapshot = null;
        }

        public synchronized boolean addIfActive(T item) {
            if (this.retired || item == null) {
                return false;
            }
            appendUnchecked(item);
            return true;
        }

        public synchronized void add(T item) {
            if (item == null) {
                return;
            }
            appendUnchecked(item);
        }

        public synchronized boolean remove(T item) {
            int n = this.size;
            if (n == 0) {
                return false;
            }
            Object[] arr = this.data;
            int idx = -1;
            if (this.indexByRef != null) {
                int candidate = this.indexByRef.getInt(item);
                if (candidate >= 0 && candidate < n && arr[candidate] == item) {
                    idx = candidate;
                } else if (!this.hasDuplicates && this.allIdentityEquals
                        && (item == null || EntityCollisionIndex.usesIdentityEquals(item))) {
                    return false;
                }
            }
            if (idx < 0) {
                for (int i = 0; i < n; i++) {
                    if (arr[i] == item || (arr[i] != null && arr[i].equals(item))) {
                        idx = i;
                        break;
                    }
                }
            }
            if (idx < 0) {
                return false;
            }
            int last = n - 1;
            Object removedObj = arr[idx];
            Object moved = arr[last];
            arr[idx] = moved;
            arr[last] = null;
            this.size = last;
            if (this.indexByRef != null) {
                if (this.indexByRef.getInt(removedObj) == idx) {
                    this.indexByRef.removeInt(removedObj);
                }
                if (idx != last && moved != null) {
                    this.indexByRef.put(moved, idx);
                }
            }
            if (last == 0) {
                this.indexByRef = null;
                this.hasDuplicates = false;
                this.allIdentityEquals = true;
                if (arr.length > Math.max(64, this.initialCapacity << 2)) {
                    this.data = new Object[this.initialCapacity];
                }
                this.cachedSnapshot = EMPTY_SNAPSHOT;
            } else {
                if (arr.length >= 256 && last <= (arr.length >>> 3)) {
                    int shrunk = Math.max(this.initialCapacity, arr.length >>> 2);
                    this.data = Arrays.copyOf(arr, shrunk);
                    if (last <= INDEX_THRESHOLD) {
                        this.indexByRef = null;
                        this.hasDuplicates = false;
                    } else if (this.indexByRef != null) {
                        this.indexByRef.trim(Math.max(64, last << 1));
                    }
                }
                this.cachedSnapshot = null;
            }
            return true;
        }

        public synchronized boolean removeAndRetireIfEmpty(T item) {
            this.remove(item);
            if (this.size == 0) {
                this.retired = true;
                this.indexByRef = null;
                this.cachedSnapshot = EMPTY_SNAPSHOT;
                return true;
            }
            return false;
        }

        /** Returns a lazily-published immutable snapshot array; callers must not mutate it. */
        public Object[] rawSnapshot() {
            Object[] snap = this.cachedSnapshot;
            if (snap != null) {
                return snap;
            }
            synchronized (this) {
                snap = this.cachedSnapshot;
                if (snap == null) {
                    int n = this.size;
                    snap = n == 0 ? EMPTY_SNAPSHOT : Arrays.copyOf(this.data, n);
                    this.cachedSnapshot = snap;
                }
                return snap;
            }
        }

        @SuppressWarnings("unchecked")
        public void collectInto(List<T> out) {
            Object[] snap = rawSnapshot();
            for (int i = 0; i < snap.length; i++) {
                T v = (T) snap[i];
                if (v != null) {
                    out.add(v);
                }
            }
        }

        @SuppressWarnings("unchecked")
        public boolean anyMatch(Predicate<T> predicate) {
            Object[] snap = rawSnapshot();
            for (int i = 0; i < snap.length; i++) {
                T v = (T) snap[i];
                if (v != null && predicate.test(v)) {
                    return true;
                }
            }
            return false;
        }

        @SuppressWarnings("unchecked")
        public void forEachSnapshot(Consumer<T> action) {
            Object[] snap = rawSnapshot();
            for (int i = 0; i < snap.length; i++) {
                T v = (T) snap[i];
                if (v != null) {
                    action.accept(v);
                }
            }
        }

        public Object[] snapshotArray() {
            return rawSnapshot();
        }
    }

    /** Captured outbound delta packet from a parallel tracking worker for single-writer host flush. */
    public record OutboundEntry(Set<ServerPlayerConnection> seenBy, Packet<?> packet) {
    }

    private static final AtomicInteger ACTIVE_PACKET_CAPTURES = new AtomicInteger();
    private static final ThreadLocal<List<OutboundEntry>> WORKER_OUTBOUND_CAPTURE = new ThreadLocal<>();

    /** Begins capturing TrackedEntity.broadcast packets on the calling worker thread. */
    public static List<OutboundEntry> beginParallelPacketCapture() {
        List<OutboundEntry> buf = new ArrayList<>(64);
        ACTIVE_PACKET_CAPTURES.incrementAndGet();
        WORKER_OUTBOUND_CAPTURE.set(buf);
        return buf;
    }

    /** Ends parallel outbound packet capture on the calling worker thread. */
    public static void endParallelPacketCapture() {
        List<OutboundEntry> prev = WORKER_OUTBOUND_CAPTURE.get();
        WORKER_OUTBOUND_CAPTURE.remove();
        if (prev != null) {
            ACTIVE_PACKET_CAPTURES.decrementAndGet();
        }
    }

    /** Captures a TrackedEntity.broadcast packet when invoked from a Phase 1 tracking worker. */
    public static boolean tryCaptureParallelPacket(Set<ServerPlayerConnection> seenBy, Packet<?> packet) {
        if (ACTIVE_PACKET_CAPTURES.get() == 0) {
            return false;
        }
        List<OutboundEntry> buf = WORKER_OUTBOUND_CAPTURE.get();
        if (buf == null) {
            return false;
        }
        if (seenBy != null && !seenBy.isEmpty() && packet != null) {
            buf.add(new OutboundEntry(seenBy, packet));
        }
        return true;
    }

    /** Single-writer host flush of captured worker outbound packets. */
    public static void flushCapturedPackets(List<OutboundEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        for (int i = 0, n = entries.size(); i < n; i++) {
            OutboundEntry e = entries.get(i);
            Set<ServerPlayerConnection> seen = e.seenBy();
            if (seen == null || seen.isEmpty()) {
                continue;
            }
            Packet<?> pkt = e.packet();
            for (ServerPlayerConnection conn : seen) {
                conn.send(pkt);
            }
        }
    }

    private record Entry(Entity entity, ChunkMap.TrackedEntity tracker, long cellKey,
                         long playerCellKey, int scaledRange, boolean global) {
    }

    /** Bridge implemented by ChunkMap mixin to expose its spatial grid and live ticking holders. */
    public interface SpatialTrackerBridge {
        SpatialTrackerGrid prts$trackerGrid();

        Iterable<net.minecraft.server.level.ChunkHolder> prts$tickingHolders();

        default net.minecraft.server.level.ChunkHolder[] prts$tickingHoldersArray() {
            return null;
        }

        default boolean prts$anyPlayerCloseForSpawning(net.minecraft.world.level.ChunkPos pos) {
            return true;
        }

        default java.util.List<net.minecraft.server.level.ServerPlayer> prts$playersCloseForSpawning(
                net.minecraft.world.level.ChunkPos pos) {
            return null;
        }

        default java.util.concurrent.CompletableFuture<Void> prts$startParallelTrackingAsync() {
            return null;
        }

        default void prts$finishParallelTracking() {
        }

        default void prts$tickTracker() {
        }

        default void prts$enqueueDirtyHolder(net.minecraft.server.level.ChunkHolder holder) {
        }

        default java.util.concurrent.ConcurrentLinkedQueue<net.minecraft.server.level.ChunkHolder> prts$dirtyBroadcastHolders() {
            return null;
        }
    }

    /** Bridge implemented by TrackedEntity mixin to expose tracking fields without reflection. */
    public interface TrackedEntityBridge {
        Entity prts$entity();

        SectionPos prts$lastSectionPos();

        void prts$setLastSectionPos(SectionPos pos);

        net.minecraft.server.level.ServerEntity prts$serverEntity();

        java.util.Set<net.minecraft.server.network.ServerPlayerConnection> prts$seenBy();

        default int prts$effectiveRange() {
            Entity e = prts$entity();
            return e == null ? 64 : e.getType().clientTrackingRange() * 16;
        }
    }

    /** Bridge on ServerEntity exposing whether lastPassengers still holds a recently dismounted entity. */
    public interface ServerEntityPassengerBridge {
        boolean prts$hasLastPassengers();
    }

    private static final class MoveStamp {
        long tick;
        double x;
        double z;

        MoveStamp(long tick, double x, double z) {
            this.tick = tick;
            this.x = x;
            this.z = z;
        }
    }

    /** Records that a player moved; consumed by parallel ChunkMap.tick() when displacement crosses threshold. */
    public void markPlayerMoved(ServerPlayer player) {
        if (player == null) {
            return;
        }
        int id = player.getId();
        MoveStamp stamp = moveStamps.get(id);
        if (stamp == null) {
            moveStamps.put(id, new MoveStamp(Long.MIN_VALUE, player.getX(), player.getZ()));
        }
    }

    /** Returns true if player moved at least distSqThreshold since the last parallel tracker refresh. */
    public boolean consumePlayerMoved(ServerPlayer player, long gameTime, double distSqThreshold) {
        if (player == null) {
            return false;
        }
        int id = player.getId();
        MoveStamp stamp = moveStamps.get(id);
        double px = player.getX();
        double pz = player.getZ();
        if (stamp == null) {
            moveStamps.put(id, new MoveStamp(gameTime, px, pz));
            return true;
        }
        if (stamp.tick == Long.MIN_VALUE) {
            stamp.tick = gameTime;
            stamp.x = px;
            stamp.z = pz;
            return true;
        }
        double dx = px - stamp.x;
        double dz = pz - stamp.z;
        if (dx * dx + dz * dz >= distSqThreshold || (gameTime - stamp.tick) >= 12L) {
            stamp.tick = gameTime;
            stamp.x = px;
            stamp.z = pz;
            return true;
        }
        return false;
    }

    private final ConcurrentLongObjectMap<CompactSlab<ChunkMap.TrackedEntity>> cells =
        new ConcurrentLongObjectMap<>();
    private final ConcurrentLongObjectMap<CompactSlab<ServerPlayer>> playerCells =
        new ConcurrentLongObjectMap<>();
    private final ConcurrentHashMap<Integer, Entry> byId = new ConcurrentHashMap<>();
    private final CompactSlab<ChunkMap.TrackedEntity> globalTrackers = new CompactSlab<>(16);
    private final CompactSlab<ServerPlayer> globalPlayers = new CompactSlab<>(8);
    private final ConcurrentHashMap<Integer, MoveStamp> moveStamps = new ConcurrentHashMap<>();

    private void addToCell(long key, long pKey, ChunkMap.TrackedEntity tracker, Entity entity) {
        while (true) {
            CompactSlab<ChunkMap.TrackedEntity> slab = cells.computeIfAbsent(key, () -> new CompactSlab<>(8));
            if (slab.addIfActive(tracker)) {
                break;
            }
            cells.remove(key, slab);
        }
        if (entity instanceof ServerPlayer player) {
            while (true) {
                CompactSlab<ServerPlayer> pSlab = playerCells.computeIfAbsent(pKey, () -> new CompactSlab<>(4));
                if (pSlab.addIfActive(player)) {
                    break;
                }
                playerCells.remove(pKey, pSlab);
            }
        }
    }

    /** Registers or refreshes one tracked entity in its 64x64 cell and global fallback if needed. */
    public void add(Entity entity, ChunkMap.TrackedEntity tracker, int scaledRange,
                    int serverViewDistance) {
        if (entity == null || tracker == null) {
            return;
        }
        long key = cellKey(entity);
        long pKey = playerCellKey(entity);
        boolean global = isGlobal(entity, scaledRange, serverViewDistance);
        Entry prev = byId.put(entity.getId(), new Entry(entity, tracker, key, pKey, scaledRange, global));
        if (prev != null) {
            removeFromCell(prev.cellKey, prev.playerCellKey, prev.tracker, prev.entity);
            if (prev.global) {
                globalTrackers.remove(prev.tracker);
                if (prev.entity instanceof ServerPlayer p) {
                    globalPlayers.remove(p);
                }
            }
        }
        addToCell(key, pKey, tracker, entity);
        if (global) {
            globalTrackers.add(tracker);
            if (entity instanceof ServerPlayer player) {
                globalPlayers.add(player);
            }
        }
    }

    /** Removes one tracked entity from its cell and global sets. */
    public void remove(int entityId) {
        moveStamps.remove(entityId);
        Entry prev = byId.remove(entityId);
        if (prev == null) {
            return;
        }
        removeFromCell(prev.cellKey, prev.playerCellKey, prev.tracker, prev.entity);
        if (prev.global) {
            globalTrackers.remove(prev.tracker);
            if (prev.entity instanceof ServerPlayer player) {
                globalPlayers.remove(player);
            }
        }
    }

    /** Updates one entity's grid cell and vehicle/global membership after movement. */
    public void syncEntity(Entity entity, int serverViewDistance) {
        if (entity == null) {
            return;
        }
        Entry cur = byId.get(entity.getId());
        if (cur == null) {
            return;
        }
        long newKey = cellKey(entity);
        long newPKey = playerCellKey(entity);
        boolean nowGlobal = cur.global || isGlobal(entity, cur.scaledRange, serverViewDistance);
        if (newKey == cur.cellKey && newPKey == cur.playerCellKey && nowGlobal == cur.global) {
            return;
        }
        if (newKey != cur.cellKey || newPKey != cur.playerCellKey) {
            removeFromCell(cur.cellKey, cur.playerCellKey, cur.tracker, entity);
            addToCell(newKey, newPKey, cur.tracker, entity);
        }
        if (nowGlobal && !cur.global) {
            globalTrackers.add(cur.tracker);
            if (entity instanceof ServerPlayer player) {
                globalPlayers.add(player);
            }
        }
        byId.put(entity.getId(), new Entry(entity, cur.tracker, newKey, newPKey, cur.scaledRange, nowGlobal));
    }

    /** Reconciles grid cells for all tracked entities that crossed a 64-block cell boundary. */
    public void syncAll(int serverViewDistance) {
        for (Entry cur : byId.values()) {
            Entity entity = cur.entity;
            long newKey = cellKey(entity);
            boolean nowGlobal = cur.global || isGlobal(entity, cur.scaledRange, serverViewDistance);
            if (newKey != cur.cellKey || nowGlobal != cur.global) {
                syncEntity(entity, serverViewDistance);
            }
        }
    }

    /** Collects tracked entities within the view-bounded local cells (plus prior cells and globals). */
    public ObjectCollection<ChunkMap.TrackedEntity> collectNear(ServerPlayer player,
                                                                SectionPos lastSectionPos,
                                                                ChunkMap.TrackedEntity selfTracker,
                                                                int serverViewDistance) {
        syncEntity(player, serverViewDistance);
        int r = cellRadiusForView(serverViewDistance);
        int nx = Mth.floor(player.getX()) >> CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> SECTION_TO_CELL_SHIFT);
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> SECTION_TO_CELL_SHIFT);
        ObjectArrayList<ChunkMap.TrackedEntity> result = new ObjectArrayList<>(32);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ChunkMap.TrackedEntity> bucket = cells.get(mixCell(nx + dx, nz + dz));
                if (bucket != null) {
                    bucket.collectInto(result);
                }
            }
        }
        if (ox != nx || oz != nz) {
            for (int dx = -r; dx <= r; dx++) {
                int cx = ox + dx;
                for (int dz = -r; dz <= r; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= r && Math.abs(cz - nz) <= r) {
                        continue;
                    }
                    CompactSlab<ChunkMap.TrackedEntity> bucket = cells.get(mixCell(cx, cz));
                    if (bucket != null) {
                        bucket.collectInto(result);
                    }
                }
            }
        }
        boolean sawSelf = false;
        if (selfTracker != null) {
            for (int i = 0, n = result.size(); i < n; i++) {
                if (result.get(i) == selfTracker) {
                    sawSelf = true;
                    break;
                }
            }
        }
        if (!globalTrackers.isEmpty()) {
            Object[] globals = globalTrackers.snapshotArray();
            for (int i = 0; i < globals.length; i++) {
                ChunkMap.TrackedEntity te = (ChunkMap.TrackedEntity) globals[i];
                if (te == selfTracker) {
                    if (sawSelf) {
                        continue;
                    }
                    sawSelf = true;
                }
                result.add(te);
            }
        }
        if (!sawSelf && selfTracker != null) {
            result.add(selfTracker);
        }
        return result;
    }

    /** Collects players within the view-bounded local cells (plus prior cells and globals). */
    public List<ServerPlayer> collectNearPlayers(ServerPlayer player, SectionPos lastSectionPos) {
        return collectNearPlayers(player, lastSectionPos, 8);
    }

    /** Collects players within the view-bounded local 128-block cells for a given serverViewDistance. */
    public List<ServerPlayer> collectNearPlayers(ServerPlayer player, SectionPos lastSectionPos,
                                                 int serverViewDistance) {
        int r = playerCellRadiusForBlocks(Math.min(NORMAL_RANGE_LIMIT, Math.max(2, serverViewDistance) * 16));
        int nx = Mth.floor(player.getX()) >> PLAYER_CELL_SHIFT;
        int nz = Mth.floor(player.getZ()) >> PLAYER_CELL_SHIFT;
        int ox = lastSectionPos == null ? nx : (lastSectionPos.x() >> (PLAYER_CELL_SHIFT - 4));
        int oz = lastSectionPos == null ? nz : (lastSectionPos.z() >> (PLAYER_CELL_SHIFT - 4));
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(nx + dx, nz + dz));
                if (bucket != null) {
                    bucket.collectInto(result);
                }
            }
        }
        if (ox != nx || oz != nz) {
            for (int dx = -r; dx <= r; dx++) {
                int cx = ox + dx;
                for (int dz = -r; dz <= r; dz++) {
                    int cz = oz + dz;
                    if (Math.abs(cx - nx) <= r && Math.abs(cz - nz) <= r) {
                        continue;
                    }
                    CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx, cz));
                    if (bucket != null) {
                        bucket.collectInto(result);
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] globals = globalPlayers.snapshotArray();
            for (int i = 0; i < globals.length; i++) {
                ServerPlayer p = (ServerPlayer) globals[i];
                if (!result.contains(p)) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    /** Collects players within 128 blocks of one block position (plus globals). */
    public List<ServerPlayer> collectNearPlayersAt(int blockX, int blockZ) {
        return collectNearPlayersAt(blockX, blockZ, 128);
    }

    /** Collects players within maxDistanceBlocks of one block position using 128-block cells. */
    public List<ServerPlayer> collectNearPlayersAt(int blockX, int blockZ, int maxDistanceBlocks) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        List<ServerPlayer> result = new ArrayList<>(8);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket != null) {
                    bucket.collectInto(result);
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] globals = globalPlayers.snapshotArray();
            for (int i = 0; i < globals.length; i++) {
                ServerPlayer p = (ServerPlayer) globals[i];
                if (!result.contains(p)) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    /** Zero-allocation predicate check over players within maxDistanceBlocks of (blockX, blockZ). */
    public boolean anyNearPlayerMatching(int blockX, int blockZ, int maxDistanceBlocks,
                                         Predicate<ServerPlayer> predicate) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        CompactSlab<ServerPlayer> center = playerCells.get(mixCell(cx, cz));
        if (center != null && center.anyMatch(predicate)) {
            return true;
        }
        for (int ring = 1; ring <= r; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                CompactSlab<ServerPlayer> top = playerCells.get(mixCell(cx + dx, cz - ring));
                if (top != null && top.anyMatch(predicate)) {
                    return true;
                }
                CompactSlab<ServerPlayer> bot = playerCells.get(mixCell(cx + dx, cz + ring));
                if (bot != null && bot.anyMatch(predicate)) {
                    return true;
                }
            }
            for (int dz = -ring + 1; dz <= ring - 1; dz++) {
                CompactSlab<ServerPlayer> left = playerCells.get(mixCell(cx - ring, cz + dz));
                if (left != null && left.anyMatch(predicate)) {
                    return true;
                }
                CompactSlab<ServerPlayer> right = playerCells.get(mixCell(cx + ring, cz + dz));
                if (right != null && right.anyMatch(predicate)) {
                    return true;
                }
            }
        }
        return !globalPlayers.isEmpty() && globalPlayers.anyMatch(predicate);
    }

    /** Callback scan over players within maxDistanceBlocks of (blockX, blockZ). */
    public void forEachNearPlayerAt(int blockX, int blockZ, int maxDistanceBlocks,
                                    Consumer<ServerPlayer> consumer) {
        int r = playerCellRadiusForBlocks(maxDistanceBlocks);
        int cx = blockX >> PLAYER_CELL_SHIFT;
        int cz = blockZ >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket != null) {
                    bucket.forEachSnapshot(consumer);
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            globalPlayers.forEachSnapshot(p -> {
                int px = Mth.floor(p.getX()) >> PLAYER_CELL_SHIFT;
                int pz = Mth.floor(p.getZ()) >> PLAYER_CELL_SHIFT;
                if (Math.abs(px - cx) > r || Math.abs(pz - cz) > r) {
                    consumer.accept(p);
                }
            });
        }
    }

    /** Zero-allocation in-place nearest-player scan over 128-block playerCells within searchBlocks. */
    @Nullable
    public ServerPlayer findNearestPlayer(double x, double y, double z, double maxDistance,
                                          int searchBlocks, @Nullable Predicate<Entity> predicate) {
        int r = playerCellRadiusForBlocks(searchBlocks);
        int cx = Mth.floor(x) >> PLAYER_CELL_SHIFT;
        int cz = Mth.floor(z) >> PLAYER_CELL_SHIFT;
        double limitSq = maxDistance >= 0.0D ? maxDistance * maxDistance : -1.0D;
        double bestDistSq = -1.0D;
        ServerPlayer nearest = null;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                Object[] snap = bucket.rawSnapshot();
                for (int i = 0, n = snap.length; i < n; i++) {
                    ServerPlayer player = (ServerPlayer) snap[i];
                    if (player == null || (predicate != null && !predicate.test(player))) {
                        continue;
                    }
                    double distSq = player.distanceToSqr(x, y, z);
                    if ((limitSq < 0.0D || distSq < limitSq)
                        && (bestDistSq == -1.0D || distSq < bestDistSq)) {
                        bestDistSq = distSq;
                        nearest = player;
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] snap = globalPlayers.rawSnapshot();
            for (int i = 0, n = snap.length; i < n; i++) {
                ServerPlayer player = (ServerPlayer) snap[i];
                if (player == null || (predicate != null && !predicate.test(player))) {
                    continue;
                }
                double distSq = player.distanceToSqr(x, y, z);
                if ((limitSq < 0.0D || distSq < limitSq)
                    && (bestDistSq == -1.0D || distSq < bestDistSq)) {
                    bestDistSq = distSq;
                    nearest = player;
                }
            }
        }
        return nearest;
    }

    /** Callback for every non-spectator player within spawning range (< 128 blocks) of chunkPosLong. */
    public void forEachNearPlayerCloseForSpawning(long chunkPosLong, Consumer<ServerPlayer> action) {
        int midX = (ChunkPos.getX(chunkPosLong) << 4) + 8;
        int midZ = (ChunkPos.getZ(chunkPosLong) << 4) + 8;
        double mx = midX;
        double mz = midZ;
        int r = playerCellRadiusForBlocks(128);
        int cx = midX >> PLAYER_CELL_SHIFT;
        int cz = midZ >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                Object[] snap = bucket.rawSnapshot();
                for (int i = 0, n = snap.length; i < n; i++) {
                    ServerPlayer player = (ServerPlayer) snap[i];
                    if (player != null && !player.isSpectator()) {
                        double pdx = mx - player.getX();
                        double pdz = mz - player.getZ();
                        if (pdx * pdx + pdz * pdz < 16384.0D) {
                            action.accept(player);
                        }
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] snap = globalPlayers.rawSnapshot();
            for (int i = 0, n = snap.length; i < n; i++) {
                ServerPlayer player = (ServerPlayer) snap[i];
                if (player != null && !player.isSpectator()) {
                    double pdx = mx - player.getX();
                    double pdz = mz - player.getZ();
                    if (pdx * pdx + pdz * pdz < 16384.0D) {
                        action.accept(player);
                    }
                }
            }
        }
    }

    /** Zero-allocation check matching vanilla ChunkMap.playerIsCloseEnoughForSpawning (< 128 blocks). */
    public boolean anyNearPlayerCloseForSpawning(ChunkPos chunkPos) {
        double midX = chunkPos.getMiddleBlockX();
        double midZ = chunkPos.getMiddleBlockZ();
        int r = playerCellRadiusForBlocks(128);
        int cx = chunkPos.getMiddleBlockX() >> PLAYER_CELL_SHIFT;
        int cz = chunkPos.getMiddleBlockZ() >> PLAYER_CELL_SHIFT;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                Object[] snap = bucket.rawSnapshot();
                for (int i = 0, n = snap.length; i < n; i++) {
                    ServerPlayer player = (ServerPlayer) snap[i];
                    if (player != null && !player.isSpectator()) {
                        double pdx = midX - player.getX();
                        double pdz = midZ - player.getZ();
                        if (pdx * pdx + pdz * pdz < 16384.0D) {
                            return true;
                        }
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] snap = globalPlayers.rawSnapshot();
            for (int i = 0, n = snap.length; i < n; i++) {
                ServerPlayer player = (ServerPlayer) snap[i];
                if (player != null && !player.isSpectator()) {
                    double pdx = midX - player.getX();
                    double pdz = midZ - player.getZ();
                    if (pdx * pdx + pdz * pdz < 16384.0D) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Zero-allocation check for any alive non-spectator player within distance blocks. */
    public boolean hasNearbyAlivePlayer(double x, double y, double z, double distance) {
        int r = playerCellRadiusForBlocks((int) Math.ceil(Math.max(1.0D, distance)));
        int cx = Mth.floor(x) >> PLAYER_CELL_SHIFT;
        int cz = Mth.floor(z) >> PLAYER_CELL_SHIFT;
        double limitSq = distance >= 0.0D ? distance * distance : -1.0D;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ServerPlayer> bucket = playerCells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                Object[] snap = bucket.rawSnapshot();
                for (int i = 0, n = snap.length; i < n; i++) {
                    ServerPlayer player = (ServerPlayer) snap[i];
                    if (player != null
                        && EntitySelector.NO_SPECTATORS.test(player)
                        && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(player)
                        && (limitSq < 0.0D || player.distanceToSqr(x, y, z) < limitSq)) {
                        return true;
                    }
                }
            }
        }
        if (!globalPlayers.isEmpty()) {
            Object[] snap = globalPlayers.rawSnapshot();
            for (int i = 0, n = snap.length; i < n; i++) {
                ServerPlayer player = (ServerPlayer) snap[i];
                if (player != null
                    && EntitySelector.NO_SPECTATORS.test(player)
                    && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(player)
                    && (limitSq < 0.0D || player.distanceToSqr(x, y, z) < limitSq)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Collects tracked Mobs within radiusBlocks around one block position for local path invalidation. */
    public List<Mob> collectNearMobsAt(int blockX, int blockZ, int radiusBlocks) {
        int r = cellRadiusForBlocks(radiusBlocks);
        int cx = blockX >> CELL_SHIFT;
        int cz = blockZ >> CELL_SHIFT;
        List<Mob> result = new ArrayList<>(16);
        List<ChunkMap.TrackedEntity> tmp = new ArrayList<>(32);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                CompactSlab<ChunkMap.TrackedEntity> bucket = cells.get(mixCell(cx + dx, cz + dz));
                if (bucket == null) {
                    continue;
                }
                tmp.clear();
                bucket.collectInto(tmp);
                for (int i = 0, n = tmp.size(); i < n; i++) {
                    if ((Object) tmp.get(i) instanceof TrackedEntityBridge bridge
                        && bridge.prts$entity() instanceof Mob mob) {
                        result.add(mob);
                    }
                }
            }
        }
        if (!globalTrackers.isEmpty()) {
            Object[] globals = globalTrackers.snapshotArray();
            for (int i = 0; i < globals.length; i++) {
                if (globals[i] instanceof TrackedEntityBridge bridge
                    && bridge.prts$entity() instanceof Mob mob && !result.contains(mob)) {
                    result.add(mob);
                }
            }
        }
        return result;
    }

    /** Returns true when a sub-4-block move within the same 16-block section can safely coalesce
     * its redundant entity-map tracker scan; refreshes immediately on section crossings, >=4 block
     * displacement, or every 12 ticks. */
    public boolean shouldCoalesceMove(ServerPlayer player, long gameTime, SectionPos lastSectionPos) {
        if (lastSectionPos == null
            || (player.getBlockX() >> 4) != lastSectionPos.x()
            || (player.getBlockY() >> 4) != lastSectionPos.y()
            || (player.getBlockZ() >> 4) != lastSectionPos.z()) {
            moveStamps.put(player.getId(), new MoveStamp(gameTime, player.getX(), player.getZ()));
            return false;
        }
        MoveStamp stamp = moveStamps.get(player.getId());
        if (stamp != null && gameTime >= stamp.tick && (gameTime - stamp.tick) < 12L) {
            double dx = player.getX() - stamp.x;
            double dz = player.getZ() - stamp.z;
            if (dx * dx + dz * dz < 16.0D) {
                return true;
            }
            stamp.tick = gameTime;
            stamp.x = player.getX();
            stamp.z = player.getZ();
            return false;
        }
        if (stamp == null) {
            moveStamps.put(player.getId(), new MoveStamp(gameTime, player.getX(), player.getZ()));
        } else {
            stamp.tick = gameTime;
            stamp.x = player.getX();
            stamp.z = player.getZ();
        }
        return false;
    }

    private void removeFromCell(long key, long pKey, ChunkMap.TrackedEntity tracker, Entity entity) {
        CompactSlab<ChunkMap.TrackedEntity> bucket = cells.get(key);
        if (bucket != null && bucket.removeAndRetireIfEmpty(tracker)) {
            cells.remove(key, bucket);
        }
        if (entity instanceof ServerPlayer player) {
            CompactSlab<ServerPlayer> pb = playerCells.get(pKey);
            if (pb != null && pb.removeAndRetireIfEmpty(player)) {
                playerCells.remove(pKey, pb);
            }
        }
    }

    private static int cellRadiusForView(int serverViewDistance) {
        int blocks = Math.min(NORMAL_RANGE_LIMIT, Math.max(2, serverViewDistance) * 16);
        return cellRadiusForBlocks(blocks);
    }

    private static int cellRadiusForBlocks(int blocks) {
        int clamped = Math.max(CELL_SIZE, Math.min(NORMAL_RANGE_LIMIT, blocks));
        return (clamped + CELL_SIZE - 1) >> CELL_SHIFT;
    }

    private static int playerCellRadiusForBlocks(int blocks) {
        int clamped = Math.max(PLAYER_CELL_SIZE, Math.min(NORMAL_RANGE_LIMIT, blocks));
        return (clamped + PLAYER_CELL_SIZE - 1) >> PLAYER_CELL_SHIFT;
    }

    private static boolean isGlobal(Entity entity, int scaledRange, int serverViewDistance) {
        int viewCap = Math.max(2, serverViewDistance) * 16;
        return Math.min(scaledRange, viewCap) > NORMAL_RANGE_LIMIT || entity.isVehicle();
    }

    private static long mixCell(int cx, int cz) {
        return ChunkPos.asLong(cx, cz) * FIBONACCI_MIX;
    }

    private static long cellKey(Entity entity) {
        return mixCell(Mth.floor(entity.getX()) >> CELL_SHIFT,
            Mth.floor(entity.getZ()) >> CELL_SHIFT);
    }

    private static long playerCellKey(Entity entity) {
        return mixCell(Mth.floor(entity.getX()) >> PLAYER_CELL_SHIFT,
            Mth.floor(entity.getZ()) >> PLAYER_CELL_SHIFT);
    }

    /** Per-tick primitive 64x64 spatial index over players that moved this tick, turning
     * ChunkMap's O(entities * movedPlayers) tracking scan into O(local) L1-resident probes. */
    public static final class MovedPlayerGrid {
        private final ServerPlayer[] players;
        private final int[] bx;
        private final int[] bz;
        private final int count;
        private final long[] cellKeys;
        private final int[] cellHead;
        private final int[] nextIdx;
        private final int cellMask;
        private final int[] idKeys;
        private final int[] idToIdx;
        private final int idMask;

        private MovedPlayerGrid(ServerPlayer[] players, int[] bx, int[] bz, int count) {
            this.players = players;
            this.bx = bx;
            this.bz = bz;
            this.count = count;
            int cap = Integer.highestOneBit(Math.max(16, count * 2)) << 1;
            int mask = cap - 1;
            this.cellMask = mask;
            this.cellKeys = new long[cap];
            this.cellHead = new int[cap];
            this.nextIdx = new int[count];
            this.idMask = mask;
            this.idKeys = new int[cap];
            this.idToIdx = new int[cap];
            for (int m = 0; m < count; m++) {
                long ck = ChunkPos.asLong(bx[m] >> CELL_SHIFT, bz[m] >> CELL_SHIFT);
                int slot = ((int) (ck * FIBONACCI_MIX >>> 32)) & mask;
                while (cellHead[slot] != 0 && cellKeys[slot] != ck) {
                    slot = (slot + 1) & mask;
                }
                if (cellHead[slot] == 0) {
                    cellKeys[slot] = ck;
                }
                nextIdx[m] = cellHead[slot];
                cellHead[slot] = m + 1;

                int pid = players[m].getId();
                int islot = ((pid * 0x9E3779B9) >>> 16) & mask;
                while (idToIdx[islot] != 0 && idKeys[islot] != pid) {
                    islot = (islot + 1) & mask;
                }
                idKeys[islot] = pid;
                idToIdx[islot] = m + 1;
            }
        }

        public static MovedPlayerGrid build(ServerPlayer[] players, int[] bx, int[] bz, int count) {
            return count >= 8 ? new MovedPlayerGrid(players, bx, bz, count) : null;
        }

        private int movedIndexOf(int playerId) {
            int slot = ((playerId * 0x9E3779B9) >>> 16) & idMask;
            while (true) {
                int entry = idToIdx[slot];
                if (entry == 0) {
                    return -1;
                }
                if (idKeys[slot] == playerId) {
                    return entry - 1;
                }
                slot = (slot + 1) & idMask;
            }
        }

        /** Read-only check returning true when any moved player may enter or leave this entity's
         * tracking range so pairing updates can execute safely on the main thread. */
        public boolean needsPairingUpdate(Entity entity, int ex, int ez, int effectiveRange,
                                          int checkRange, Set<ServerPlayerConnection> seen) {
            double rangeSq = (double) effectiveRange * (double) effectiveRange;
            int minCx = (ex - checkRange) >> CELL_SHIFT;
            int maxCx = (ex + checkRange) >> CELL_SHIFT;
            int minCz = (ez - checkRange) >> CELL_SHIFT;
            int maxCz = (ez + checkRange) >> CELL_SHIFT;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    long ck = ChunkPos.asLong(cx, cz);
                    int slot = ((int) (ck * FIBONACCI_MIX >>> 32)) & cellMask;
                    int head;
                    while ((head = cellHead[slot]) != 0) {
                        if (cellKeys[slot] == ck) {
                            for (int cur = head; cur != 0; cur = nextIdx[cur - 1]) {
                                int m = cur - 1;
                                ServerPlayer mp = players[m];
                                if (mp == entity) {
                                    continue;
                                }
                                double dx = mp.getX() - entity.getX();
                                double dz = mp.getZ() - entity.getZ();
                                boolean within = dx * dx + dz * dz <= rangeSq;
                                boolean currentlySeen = seen != null && seen.contains(mp.connection);
                                if (within != currentlySeen) {
                                    return true;
                                }
                            }
                            break;
                        }
                        slot = (slot + 1) & cellMask;
                    }
                }
            }
            if (seen == null || seen.isEmpty()) {
                return false;
            }
            for (ServerPlayerConnection conn : seen) {
                ServerPlayer sp = conn.getPlayer();
                if (sp == entity) {
                    continue;
                }
                int m = movedIndexOf(sp.getId());
                if (m >= 0) {
                    double dx = sp.getX() - entity.getX();
                    double dz = sp.getZ() - entity.getZ();
                    if (dx * dx + dz * dz > rangeSq) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Invokes tracker.updatePlayer for every moved player within checkRange or already in seen,
         * matching the exact set of pairs of a full movedArr scan without CME on seen removal. */
        public void updateTracker(ChunkMap.TrackedEntity tracker, Entity entity, int ex, int ez,
                                  int checkRange, Set<ServerPlayerConnection> seen,
                                  ServerPlayer[] outBuf) {
            int minCx = (ex - checkRange) >> CELL_SHIFT;
            int maxCx = (ex + checkRange) >> CELL_SHIFT;
            int minCz = (ez - checkRange) >> CELL_SHIFT;
            int maxCz = (ez + checkRange) >> CELL_SHIFT;
            for (int cx = minCx; cx <= maxCx; cx++) {
                for (int cz = minCz; cz <= maxCz; cz++) {
                    long ck = ChunkPos.asLong(cx, cz);
                    int slot = ((int) (ck * FIBONACCI_MIX >>> 32)) & cellMask;
                    int head;
                    while ((head = cellHead[slot]) != 0) {
                        if (cellKeys[slot] == ck) {
                            for (int cur = head; cur != 0; cur = nextIdx[cur - 1]) {
                                int m = cur - 1;
                                ServerPlayer mp = players[m];
                                if (mp != entity
                                    && Math.abs(bx[m] - ex) <= checkRange
                                    && Math.abs(bz[m] - ez) <= checkRange) {
                                    tracker.updatePlayer(mp);
                                }
                            }
                            break;
                        }
                        slot = (slot + 1) & cellMask;
                    }
                }
            }
            if (seen == null || seen.isEmpty()) {
                return;
            }
            int outCount = 0;
            List<ServerPlayer> overflow = null;
            for (ServerPlayerConnection conn : seen) {
                ServerPlayer sp = conn.getPlayer();
                if (sp == entity) {
                    continue;
                }
                int m = movedIndexOf(sp.getId());
                if (m >= 0 && (Math.abs(bx[m] - ex) > checkRange || Math.abs(bz[m] - ez) > checkRange)) {
                    if (outCount < outBuf.length) {
                        outBuf[outCount++] = sp;
                    } else {
                        if (overflow == null) {
                            overflow = new ArrayList<>(4);
                        }
                        overflow.add(sp);
                    }
                }
            }
            for (int i = 0; i < outCount; i++) {
                ServerPlayer sp = outBuf[i];
                outBuf[i] = null;
                tracker.updatePlayer(sp);
            }
            if (overflow != null) {
                for (int i = 0, on = overflow.size(); i < on; i++) {
                    tracker.updatePlayer(overflow.get(i));
                }
            }
        }
    }
}
