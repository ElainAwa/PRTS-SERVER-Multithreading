/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.save;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/**
 * Coordinates durable chunk saving across worlds: monotonic chunk dirty-revision tracking,
 * per-region serialized {@link RegionSingleWriter} dispatch, six-level {@link SaveWatermarkLedger}
 * progression ({@code PERSISTED} for background dirty saves, {@code DURABLE} after real
 * {@code FileChannel.force(true)} flushes), and five-category {@link SaveManifestVector} freezing.
 */
public final class SaveParallelRuntime {

    public static final String INCREMENTAL_AUTO_SAVE_PROPERTY = "arclight.prts.incrementalAutoSave";

    /** Returns true unless incremental periodic autosave is explicitly disabled via system property. */
    public static boolean incrementalAutoSaveEnabled() {
        String raw = System.getProperty(INCREMENTAL_AUTO_SAVE_PROPERTY);
        return raw == null || !raw.equalsIgnoreCase("false");
    }

    /** Bridge implemented by PlayerList mixin to persist one connected player per cadence slot. */
    public interface SinglePlayerSaveBridge {
        void prts$saveSinglePlayer(Object serverPlayer);
    }

    /** Bridge implemented by ChunkMap mixin to step bounded dirty-chunk + POI incremental saves. */
    public interface ChunkMapIncrementalSaveBridge {
        long[] prts$snapshotChunkKeysForIncrementalSave();

        int prts$stepIncrementalAutoSave(long[] chunkKeys, int startIndex, int maxScan, int maxDirtyEncode);

        default void prts$setSkipChunkPassInIncrementalFinalize(boolean skip) {
        }
    }

    /** Pure-Java incremental periodic autosave cadence & preemption state machine. */
    public static final class IncrementalAutoSaveSession {
        public static final int PLAYER_SAVE_CADENCE_TICKS = 4;
        public static final int CHUNK_SCAN_PER_TICK = 256;
        public static final int CHUNK_DIRTY_ENCODE_PER_TICK = 24;

        private final java.util.ArrayDeque<Object> players;
        private final java.util.ArrayDeque<LevelEntry> levels;
        private int playerCooldown;
        private boolean cancelled;
        private boolean completed;

        public static final class LevelEntry {
            public final String worldId;
            public final Object level;
            public final long[] chunkKeys;
            public int chunkCursor;

            public LevelEntry(String worldId, Object level, long[] chunkKeys) {
                this.worldId = worldId;
                this.level = level;
                this.chunkKeys = chunkKeys == null ? new long[0] : chunkKeys;
            }
        }

        public IncrementalAutoSaveSession(java.util.List<Object> players,
                                          java.util.List<LevelEntry> levels) {
            this.players = new java.util.ArrayDeque<>(players);
            this.levels = new java.util.ArrayDeque<>(levels);
        }

        public boolean isFinished() {
            return cancelled || completed || (players.isEmpty() && levels.isEmpty());
        }

        public void cancel() {
            cancelled = true;
            players.clear();
            levels.clear();
        }

        public void cancelWorld(String worldId) {
            if (worldId == null) {
                return;
            }
            levels.removeIf(e -> worldId.equals(e.worldId));
        }

        /** Advances one server tick of incremental periodic autosave. Returns true when session finishes. */
        public boolean step(java.util.function.Predicate<Object> saveOnePlayer,
                            java.util.function.Function<LevelEntry, Boolean> stepLevelChunks,
                            java.util.function.Consumer<LevelEntry> finalizeLevel) {
            if (isFinished()) {
                completed = true;
                return true;
            }
            if (!players.isEmpty()) {
                if (playerCooldown <= 0) {
                    while (!players.isEmpty()) {
                        Object p = players.pollFirst();
                        if (saveOnePlayer.test(p)) {
                            playerCooldown = PLAYER_SAVE_CADENCE_TICKS - 1;
                            return isFinished();
                        }
                    }
                } else {
                    playerCooldown--;
                }
            }
            while (!levels.isEmpty()) {
                LevelEntry cur = levels.peekFirst();
                if (cur.chunkCursor < cur.chunkKeys.length) {
                    boolean alive = Boolean.TRUE.equals(stepLevelChunks.apply(cur));
                    if (!alive) {
                        // An unload callback may have already removed this world.
                        if (levels.peekFirst() == cur) {
                            levels.pollFirst();
                        }
                        continue;
                    }
                    return false;
                }
                levels.pollFirst();
                finalizeLevel.accept(cur);
                if (players.isEmpty() && levels.isEmpty()) {
                    completed = true;
                    return true;
                }
                return false;
            }
            if (players.isEmpty()) {
                completed = true;
                return true;
            }
            return false;
        }
    }

    /** Monotonic dirty-revision bridge implemented by {@code ChunkAccess} mixins. */
    public interface DirtyRevision {
        long prts$dirtyRevision();

        long prts$markDirtyRevision();

        /** Restores the dirty flag if a newer edit raced the clear. */
        default void prts$clearIfCurrent(long expected, java.util.function.Consumer<Boolean> setUnsaved) {
            if (prts$dirtyRevision() == expected) {
                setUnsaved.accept(false);
                if (prts$dirtyRevision() != expected) {
                    setUnsaved.accept(true);
                }
            }
        }
    }

    /** Multi-region concurrent write bridge implemented by {@code RegionFileStorageMixin}. */
    public interface RegionWriter {
        void prts$writeConcurrent(Object chunkPos, Object compoundTag) throws IOException;
    }

    /** Non-blocking per-region serial write lane so one region never stalls multiple cold workers. */
    public static final class RegionWriteLane {
        private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
        private final AtomicBoolean active = new AtomicBoolean();

        public void enqueue(Runnable task) {
            queue.offer(task);
        }

        public boolean tryAcquire() {
            return active.compareAndSet(false, true);
        }

        public Runnable poll() {
            return queue.poll();
        }

        public boolean isEmpty() {
            return queue.isEmpty();
        }

        public void release() {
            active.set(false);
        }

        /** Called by the lane owner when the executor cannot accept a drain task. */
        public void drainInline() {
            do {
                try {
                    Runnable step;
                    while ((step = poll()) != null) {
                        step.run();
                    }
                } finally {
                    release();
                }
                // A producer may have seen a busy lane between the last poll and release.
            } while (!isEmpty() && tryAcquire());
        }
    }

    private static final class WorldSaveState {
        final SaveWatermarkLedger ledger = new SaveWatermarkLedger();
        final SaveManifestVector manifestVector = new SaveManifestVector(ledger);
        final RegionSingleWriter regionWriter = new RegionSingleWriter();
        final AtomicLong revisionKeySeq = new AtomicLong();
        final AtomicLong manifestSeq = new AtomicLong();
        final Set<Long> persistedKeys = ConcurrentHashMap.newKeySet();
        volatile SaveManifestVector.Manifest lastManifest;
    }

    private static final int PERSISTED_KEYS_CAP = 16_384;

    private static final SaveParallelRuntime INSTANCE = new SaveParallelRuntime();
    private static final AtomicLong STORAGE_INSTANCE_SEQ = new AtomicLong();

    private final ConcurrentHashMap<String, WorldSaveState> worlds = new ConcurrentHashMap<>();
    private final AtomicLong savesStarted = new AtomicLong();
    private final AtomicLong savesPersisted = new AtomicLong();
    private final AtomicLong savesDurable = new AtomicLong();
    private final AtomicLong savesFailed = new AtomicLong();
    private final AtomicLong parallelSerializeBatches = new AtomicLong();
    private final AtomicLong concurrentRegionWrites = new AtomicLong();
    private final AtomicLong manifestsFrozen = new AtomicLong();
    private final AtomicLong unloadConsistencyPoints = new AtomicLong();
    private final AtomicLong incrementalAutoSavesCompleted = new AtomicLong();
    private final Set<String> closingWorlds = ConcurrentHashMap.newKeySet();

    public static SaveParallelRuntime instance() {
        return INSTANCE;
    }

    /** Builds an isolated save-state key scoped to level, dimension, storage type, and worker instance. */
    public static String storageKey(String level, String dimension, String type, long instanceId) {
        String lvl = level == null ? "" : level;
        String dim = dimension == null || dimension.isEmpty() ? "unknown" : dimension;
        String kind = type == null ? "" : type;
        return lvl + ":" + dim + ":" + kind + "#" + instanceId;
    }

    /** Allocates a fresh isolated save-state key for one IOWorker instance. */
    public static String nextStorageKey(String level, String dimension, String type) {
        return storageKey(level, dimension, type, STORAGE_INSTANCE_SEQ.incrementAndGet());
    }

    private WorldSaveState world(String worldId) {
        return worlds.computeIfAbsent(worldId == null ? "" : worldId, ignored -> new WorldSaveState());
    }

    /** Starts a tracked chunk save revision at {@code APPLIED} and returns its unique ledger key. */
    public long beginSave(String worldId, long chunkPos, long dirtyRevision) {
        WorldSaveState state = world(worldId);
        long key = state.revisionKeySeq.incrementAndGet();
        state.ledger.advance(key, SaveWatermarkLedger.Level.APPLIED,
            "chunk=" + chunkPos + ":rev=" + dirtyRevision);
        savesStarted.incrementAndGet();
        return key;
    }

    /** Advances a tracked save revision from {@code APPLIED} to {@code ENCODED}. */
    public boolean markEncoded(String worldId, long saveKey) {
        return world(worldId).ledger.advance(saveKey, SaveWatermarkLedger.Level.ENCODED, "encoded");
    }

    /** Advances a tracked save revision from {@code ENCODED} to {@code OS_ACCEPTED}. */
    public boolean markOsAccepted(String worldId, long saveKey) {
        return world(worldId).ledger.advance(saveKey, SaveWatermarkLedger.Level.OS_ACCEPTED, "os-accepted");
    }

    /** Advances a tracked save revision from {@code OS_ACCEPTED} to {@code PERSISTED}. */
    public boolean markPersisted(String worldId, long saveKey) {
        WorldSaveState state = world(worldId);
        boolean ok = state.ledger.advance(saveKey, SaveWatermarkLedger.Level.PERSISTED, "persisted");
        if (ok) {
            state.persistedKeys.add(saveKey);
            savesPersisted.incrementAndGet();
            if (state.persistedKeys.size() > PERSISTED_KEYS_CAP) {
                long minKeep = state.revisionKeySeq.get() - PERSISTED_KEYS_CAP;
                state.persistedKeys.removeIf(k -> k < minKeep || state.ledger.level(k) == null);
            }
        }
        return ok;
    }

    /** Records a save failure without clearing the obligation or claiming {@code DURABLE}. */
    public void markFailed(String worldId, long saveKey, Throwable error) {
        SaveWatermarkLedger.Failure failure = classifyFailure(error);
        world(worldId).ledger.fail(saveKey, failure);
        savesFailed.incrementAndGet();
    }

    /** Executes one region-file write serialized per region key through {@link RegionSingleWriter}. */
    public RegionSingleWriter.Result writeRegion(String worldId, String regionKey, long targetRevision,
                                                 RegionSingleWriter.Write write) {
        Objects.requireNonNull(regionKey, "regionKey");
        Objects.requireNonNull(write, "write");
        concurrentRegionWrites.incrementAndGet();
        return world(worldId).regionWriter.write(regionKey, targetRevision, write);
    }

    /** Promotes all {@code PERSISTED} chunk saves in this world to {@code DURABLE} after {@code force(true)}. */
    public int markDurableFlush(String worldId) {
        WorldSaveState state = worlds.get(worldId == null ? "" : worldId);
        if (state == null) {
            return 0;
        }
        int promoted = 0;
        for (Long key : state.persistedKeys) {
            if (state.persistedKeys.remove(key)) {
                if (state.ledger.promotePersistedToDurable(key, "fsync")) {
                    promoted++;
                    savesDurable.incrementAndGet();
                }
            }
        }
        return promoted;
    }

    /** Freezes a five-category manifest vector at a save-all, stop, or unload linearization point. */
    public SaveManifestVector.Frozen freezeManifest(
            String worldId,
            SaveManifestVector.EntryPoint entryPoint,
            long tick,
            long chunkCount,
            long entityCount,
            long poiCount,
            long metadataCount,
            long savedDataCount) {
        WorldSaveState state = world(worldId);
        Map<SaveManifestVector.Kind, Long> counts = new EnumMap<>(SaveManifestVector.Kind.class);
        counts.put(SaveManifestVector.Kind.CHUNK, chunkCount);
        counts.put(SaveManifestVector.Kind.ENTITY, entityCount);
        counts.put(SaveManifestVector.Kind.POI, poiCount);
        counts.put(SaveManifestVector.Kind.METADATA, metadataCount);
        counts.put(SaveManifestVector.Kind.SAVED_DATA, savedDataCount);
        long rev = state.manifestSeq.incrementAndGet();
        SaveManifestVector.Frozen frozen = state.manifestVector.freeze(entryPoint, rev, tick, counts);
        state.lastManifest = frozen.manifest();
        manifestsFrozen.incrementAndGet();
        if (entryPoint == SaveManifestVector.EntryPoint.UNLOAD) {
            unloadConsistencyPoints.incrementAndGet();
        }
        return frozen;
    }

    /** Classifies storage throwables into honest {@link SaveWatermarkLedger.Failure} reasons. */
    public static SaveWatermarkLedger.Failure classifyFailure(Throwable error) {
        Throwable cursor = error;
        while (cursor != null) {
            if (cursor instanceof RegionSingleWriter.ShortWriteException) {
                return SaveWatermarkLedger.Failure.SHORT_WRITE;
            }
            if (cursor instanceof CancellationException) {
                return SaveWatermarkLedger.Failure.CANCELLED;
            }
            // Wrapper messages can repeat a file name. Prefer the cause and the OS reason.
            String message = cursor instanceof FileSystemException fs ? fs.getReason()
                : cursor.getCause() == null ? cursor.getMessage() : null;
            if (message != null && isDiskFull(message)) {
                return SaveWatermarkLedger.Failure.DISK_FULL;
            }
            cursor = cursor.getCause();
        }
        return SaveWatermarkLedger.Failure.IO_ERROR;
    }

    private static boolean isDiskFull(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        return text.contains("enospc") || text.contains("no space left") || text.contains("disk full")
            || text.contains("disk is full") || text.contains("not enough space on the disk")
            || text.contains("磁盘空间不足") || text.contains("设备上没有空间");
    }

    public void noteParallelSerializeBatch() {
        parallelSerializeBatches.incrementAndGet();
    }

    public SaveWatermarkLedger ledger(String worldId) {
        return world(worldId).ledger;
    }

    public RegionSingleWriter regionWriter(String worldId) {
        return world(worldId).regionWriter;
    }

    /** Current number of pending persisted keys awaiting durable flush in one world. */
    public int persistedKeyCount(String worldId) {
        WorldSaveState state = worlds.get(worldId == null ? "" : worldId);
        return state == null ? 0 : state.persistedKeys.size();
    }

    public SaveManifestVector.Manifest lastManifest(String worldId) {
        WorldSaveState state = worlds.get(worldId == null ? "" : worldId);
        return state == null ? null : state.lastManifest;
    }

    /** Marks a world as closing so any active incremental autosave skips it immediately. */
    public void noteWorldClosing(String worldId) {
        if (worldId != null) {
            closingWorlds.add(worldId);
        }
    }

    /** Clears closing state when a world finishes unload or reloads. */
    public void clearWorldClosing(String worldId) {
        if (worldId != null) {
            closingWorlds.remove(worldId);
        }
    }

    /** Returns true if {@code worldId} is currently closing or unloading. */
    public boolean isWorldClosing(String worldId) {
        return worldId != null && closingWorlds.contains(worldId);
    }

    /** Records completion of one incremental periodic autosave session. */
    public void noteIncrementalAutoSaveCompleted() {
        incrementalAutoSavesCompleted.incrementAndGet();
    }

    public long incrementalAutoSavesCompleted() {
        return incrementalAutoSavesCompleted.get();
    }

    /** Drops per-world save state after Step 4 of the world unload consistency point completes. */
    public void unloadWorld(String worldId) {
        if (worldId != null) {
            worlds.remove(worldId);
            closingWorlds.remove(worldId);
        }
    }

    public long savesStarted() {
        return savesStarted.get();
    }

    public long savesPersisted() {
        return savesPersisted.get();
    }

    public long savesDurable() {
        return savesDurable.get();
    }

    public long savesFailed() {
        return savesFailed.get();
    }

    public long parallelSerializeBatches() {
        return parallelSerializeBatches.get();
    }

    public long concurrentRegionWrites() {
        return concurrentRegionWrites.get();
    }

    public long manifestsFrozen() {
        return manifestsFrozen.get();
    }

    public long unloadConsistencyPoints() {
        return unloadConsistencyPoints.get();
    }

    private static final class PlayerIoLane {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        boolean scheduled;
        boolean running;
    }

    private static final ThreadLocal<UUID> ASYNC_PLAYER_SAVE_UUID = new ThreadLocal<>();
    private static final ConcurrentHashMap<UUID, PlayerIoLane> PLAYER_IO_LANES = new ConcurrentHashMap<>();
    private static final AtomicLong ASYNC_PLAYER_IO_SUBMITTED = new AtomicLong();
    private static final AtomicLong ASYNC_PLAYER_IO_COMPLETED = new AtomicLong();

    /** Runs {@code action} with incremental off-thread player IO enabled for {@code playerUuid}. */
    public static void runWithAsyncPlayerSave(UUID playerUuid, Runnable action) {
        Objects.requireNonNull(action, "action");
        if (playerUuid == null) {
            action.run();
            return;
        }
        UUID previous = ASYNC_PLAYER_SAVE_UUID.get();
        ASYNC_PLAYER_SAVE_UUID.set(playerUuid);
        try {
            action.run();
        } finally {
            if (previous == null) {
                ASYNC_PLAYER_SAVE_UUID.remove();
            } else {
                ASYNC_PLAYER_SAVE_UUID.set(previous);
            }
        }
    }

    /** Returns the player UUID currently saving asynchronously on this thread, or {@code null}. */
    public static UUID activeAsyncPlayerSaveUuid() {
        return ASYNC_PLAYER_SAVE_UUID.get();
    }

    /** Enqueues a serialized off-thread IO task for {@code playerUuid}; falls back inline if rejected. */
    public static void submitPlayerIo(UUID playerUuid, Predicate<Runnable> submitter, Runnable task) {
        Objects.requireNonNull(playerUuid, "playerUuid");
        Objects.requireNonNull(submitter, "submitter");
        Objects.requireNonNull(task, "task");
        ASYNC_PLAYER_IO_SUBMITTED.incrementAndGet();
        boolean[] shouldSchedule = new boolean[1];
        PlayerIoLane lane = PLAYER_IO_LANES.compute(playerUuid, (key, existing) -> {
            PlayerIoLane cur = existing != null ? existing : new PlayerIoLane();
            synchronized (cur) {
                cur.queue.addLast(task);
                if (!cur.scheduled) {
                    cur.scheduled = true;
                    shouldSchedule[0] = true;
                }
            }
            return cur;
        });
        if (shouldSchedule[0]) {
            boolean accepted = false;
            try {
                accepted = submitter.test(() -> drainPlayerIoLane(playerUuid, lane));
            } catch (Throwable ignored) {
                accepted = false;
            }
            if (!accepted) {
                drainPlayerIoLane(playerUuid, lane);
            }
        }
    }

    private static void drainPlayerIoLane(UUID playerUuid, PlayerIoLane lane) {
        synchronized (lane) {
            // A submitter may run inline and still report rejection. Only one callback
            // can claim this lane, even if fallback races a previously queued callback.
            if (!lane.scheduled || lane.running) {
                return;
            }
            lane.running = true;
        }
        while (true) {
            Runnable next;
            synchronized (lane) {
                next = lane.queue.pollFirst();
            }
            if (next != null) {
                try {
                    next.run();
                } catch (Throwable failure) {
                    // A failing save must not strand later saves or leave login waiting forever.
                    System.getLogger(SaveParallelRuntime.class.getName()).log(System.Logger.Level.ERROR,
                        "Player I/O failed for " + playerUuid, failure);
                } finally {
                    ASYNC_PLAYER_IO_COMPLETED.incrementAndGet();
                }
                continue;
            }
            boolean[] finished = new boolean[1];
            PLAYER_IO_LANES.computeIfPresent(playerUuid, (key, cur) -> {
                if (cur != lane) {
                    finished[0] = true;
                    return cur;
                }
                synchronized (cur) {
                    if (cur.queue.isEmpty()) {
                        cur.scheduled = false;
                        cur.running = false;
                        cur.notifyAll();
                        finished[0] = true;
                        return null;
                    }
                    return cur;
                }
            });
            if (finished[0]) {
                return;
            }
        }
    }

    /** Waits until all queued async IO tasks for {@code playerUuid} have finished. */
    public static void awaitPlayerIo(UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        boolean interrupted = false;
        while (true) {
            PlayerIoLane lane = PLAYER_IO_LANES.get(playerUuid);
            if (lane == null) {
                break;
            }
            synchronized (lane) {
                while (lane.scheduled || lane.running || !lane.queue.isEmpty()) {
                    try {
                        lane.wait(50L);
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits until all queued async player IO tasks across every player have finished. */
    public static void awaitAllPlayerIo() {
        for (UUID uuid : List.copyOf(PLAYER_IO_LANES.keySet())) {
            awaitPlayerIo(uuid);
        }
    }

    public static long asyncPlayerIoSubmitted() {
        return ASYNC_PLAYER_IO_SUBMITTED.get();
    }

    public static long asyncPlayerIoCompleted() {
        return ASYNC_PLAYER_IO_COMPLETED.get();
    }

    /** Resets all state and counters; test use only. */
    public void reset() {
        awaitAllPlayerIo();
        worlds.clear();
        savesStarted.set(0L);
        savesPersisted.set(0L);
        savesDurable.set(0L);
        savesFailed.set(0L);
        parallelSerializeBatches.set(0L);
        concurrentRegionWrites.set(0L);
        manifestsFrozen.set(0L);
        unloadConsistencyPoints.set(0L);
        incrementalAutoSavesCompleted.set(0L);
        closingWorlds.clear();
        ASYNC_PLAYER_SAVE_UUID.remove();
        ASYNC_PLAYER_IO_SUBMITTED.set(0L);
        ASYNC_PLAYER_IO_COMPLETED.set(0L);
    }
}
