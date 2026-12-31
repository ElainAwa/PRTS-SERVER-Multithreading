/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Lock-free, dual-lane (main-thread vs worker-thread) on-demand profiler for block entities,
 * entities, chunks, types, and tick phases. Completely inert when idle: hooks check a single
 * volatile flag and perform zero allocations or clock reads until a profiling window is opened.
 */
public final class PrtsPerfSampler {

    private static final Logger LOGGER = LogManager.getLogger("PRTS-Perf");

    public static final int DEFAULT_DURATION_SECONDS = 10;
    public static final int MIN_DURATION_SECONDS = 5;
    public static final int MAX_DURATION_SECONDS = 30;
    public static final long DEFAULT_COOLDOWN_MS = 30_000L;

    private static final int MAX_BE_KEYS_PER_THREAD = 32_768;
    private static final int MAX_ENTITY_GROUPS_PER_THREAD = 16_384;
    private static final int MAX_HEAVY_ENTITIES_PER_THREAD = 1_024;
    private static final long HEAVY_ENTITY_THRESHOLD_NANOS = 30_000L;
    private static final int MAX_SNAPSHOT_BLOCKS = 512;
    private static final int MAX_SNAPSHOT_CHUNKS = 256;
    private static final int MAX_SNAPSHOT_ENTITY_GROUPS = 256;
    private static final int MAX_SNAPSHOT_HEAVY_ENTITIES = 128;
    private static final int MAX_SNAPSHOT_TYPES = 256;

    /** High-level tick phases attributed independently on main and worker lanes. */
    public enum Phase {
        ENTITY("Entities"),
        BLOCK_ENTITY("BlockEntities"),
        CONTRAPTION("Create Contraptions"),
        CHUNK_TICK("Chunk/RandomTick"),
        SCHEDULED_TICK("ScheduledTicks");

        private final String displayName;

        Phase(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }
    }

    public enum StartStatus {
        STARTED,
        ALREADY_RUNNING,
        COOLDOWN
    }

    public record StartOutcome(StartStatus status, int durationSeconds, int remainingSeconds,
                               String activeInitiator) {
    }

    public record PhaseEntry(Phase phase, long mainNanos, long workerNanos, long maxMainNanos,
                             long maxWorkerNanos) {
        public double mainMsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000_000.0) / ticks;
        }

        public double workerMsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000_000.0) / ticks;
        }
    }

    public record BlockEntry(String worldId, int x, int y, int z, String typeName,
                             long mainNanos, long workerNanos, long calls, long maxNanos) {
        public double mainUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000.0) / ticks;
        }

        public double workerUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000.0) / ticks;
        }

        public double maxUs() {
            return maxNanos / 1_000.0;
        }

        public long sortKey(boolean workerLane) {
            return workerLane ? workerNanos : mainNanos;
        }
    }

    public record EntityGroupEntry(String worldId, int chunkX, int chunkZ, int sampleX, int sampleY,
                                   int sampleZ, String typeName, long mainNanos, long workerNanos,
                                   long calls, long maxNanos) {
        public double mainUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000.0) / ticks;
        }

        public double workerUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000.0) / ticks;
        }

        public double avgCountPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : calls / (double) ticks;
        }

        public long sortKey(boolean workerLane) {
            return workerLane ? workerNanos : mainNanos;
        }
    }

    public record HeavyEntityEntry(String worldId, int entityId, int x, int y, int z,
                                   String typeName, long mainNanos, long workerNanos,
                                   long calls, long maxNanos) {
        public double mainUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000.0) / ticks;
        }

        public double workerUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000.0) / ticks;
        }

        public double maxUs() {
            return maxNanos / 1_000.0;
        }

        public long sortKey(boolean workerLane) {
            return workerLane ? workerNanos : mainNanos;
        }
    }

    public record ChunkEntry(String worldId, int chunkX, int chunkZ, long mainNanos,
                             long workerNanos, int blockEntityCount, double avgEntityCount,
                             String topContributor) {
        public double mainUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000.0) / ticks;
        }

        public double workerUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000.0) / ticks;
        }

        public int centerX() {
            return (chunkX << 4) + 8;
        }

        public int centerZ() {
            return (chunkZ << 4) + 8;
        }

        public long sortKey(boolean workerLane) {
            return workerLane ? workerNanos : mainNanos;
        }
    }

    public record TypeEntry(String category, String typeName, long mainNanos, long workerNanos,
                            long calls, int uniqueLocations, long maxNanos) {
        public double mainUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (mainNanos / 1_000.0) / ticks;
        }

        public double workerUsPerTick(int ticks) {
            return ticks <= 0 ? 0.0 : (workerNanos / 1_000.0) / ticks;
        }

        public long sortKey(boolean workerLane) {
            return workerLane ? workerNanos : mainNanos;
        }
    }

    public record PerfSnapshot(int sessionId, String initiator, long startedAtMs, long completedAtMs,
                               int sampledTicks, double tps, double avgMspt, double p95Mspt,
                               double maxMspt, List<PhaseEntry> phases, List<ChunkEntry> chunks,
                               List<BlockEntry> blocks, List<EntityGroupEntry> entityGroups,
                               List<HeavyEntityEntry> heavyEntities, List<TypeEntry> types,
                               long overflowBeCalls, long overflowEntityCalls) {
        public long ageSeconds() {
            return Math.max(0L, (System.currentTimeMillis() - completedAtMs) / 1000L);
        }
    }

    private static final class DualStat {
        String typeName;
        long mainNanos;
        long workerNanos;
        long calls;
        long maxNanos;
        int sampleX;
        int sampleY;
        int sampleZ;

        DualStat(String typeName) {
            this.typeName = typeName;
        }

        void add(boolean mainThread, long nanos) {
            if (mainThread) {
                this.mainNanos += nanos;
            } else {
                this.workerNanos += nanos;
            }
            this.calls++;
            if (nanos > this.maxNanos) {
                this.maxNanos = nanos;
            }
        }
    }

    private static final class ThreadCollector {
        int sessionId;
        boolean inBe;
        boolean inEntity;
        final long[] phaseMain = new long[Phase.values().length];
        final long[] phaseWorker = new long[Phase.values().length];
        final long[] phaseMaxMain = new long[Phase.values().length];
        final long[] phaseMaxWorker = new long[Phase.values().length];
        final long[] tickMainAccum = new long[Phase.values().length];

        final Map<String, Long2ObjectOpenHashMap<DualStat>> beByWorld = new HashMap<>(4);
        int beKeyCount;
        long beOverflowCalls;

        final Map<String, Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>>> entityGroupsByWorld =
            new HashMap<>(4);
        int entityGroupCount;
        long entityOverflowCalls;

        final Map<String, Long2ObjectOpenHashMap<DualStat>> heavyEntitiesByWorld = new HashMap<>(4);
        int heavyEntityCount;

        @Nullable String lastBeWorld;
        @Nullable Long2ObjectOpenHashMap<DualStat> lastBeMap;
        @Nullable String lastEntityWorld;
        @Nullable Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>> lastEntityMap;

        synchronized void recordBe(String worldId, long posLong, String typeName, boolean mainThread, long nanos) {
            Long2ObjectOpenHashMap<DualStat> map;
            if (worldId.equals(this.lastBeWorld) && this.lastBeMap != null) {
                map = this.lastBeMap;
            } else {
                map = this.beByWorld.computeIfAbsent(worldId, k -> new Long2ObjectOpenHashMap<>(256));
                this.lastBeWorld = worldId;
                this.lastBeMap = map;
            }
            DualStat stat = map.get(posLong);
            if (stat == null) {
                if (this.beKeyCount >= MAX_BE_KEYS_PER_THREAD) {
                    this.beOverflowCalls++;
                    return;
                }
                stat = new DualStat(typeName);
                map.put(posLong, stat);
                this.beKeyCount++;
            }
            stat.add(mainThread, nanos);
        }

        synchronized void recordEntity(String worldId, long chunkLong, int x, int y, int z, int entityId,
                                       String typeName, boolean mainThread, long nanos) {
            Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>> byChunk;
            if (worldId.equals(this.lastEntityWorld) && this.lastEntityMap != null) {
                byChunk = this.lastEntityMap;
            } else {
                byChunk = this.entityGroupsByWorld.computeIfAbsent(worldId,
                    k -> new Long2ObjectOpenHashMap<>(128));
                this.lastEntityWorld = worldId;
                this.lastEntityMap = byChunk;
            }
            Object2ObjectOpenHashMap<String, DualStat> byType = byChunk.get(chunkLong);
            if (byType == null) {
                if (this.entityGroupCount >= MAX_ENTITY_GROUPS_PER_THREAD) {
                    this.entityOverflowCalls++;
                    return;
                }
                byType = new Object2ObjectOpenHashMap<>(8);
                byChunk.put(chunkLong, byType);
            }
            DualStat group = byType.get(typeName);
            if (group == null) {
                if (this.entityGroupCount >= MAX_ENTITY_GROUPS_PER_THREAD) {
                    this.entityOverflowCalls++;
                    return;
                }
                group = new DualStat(typeName);
                group.sampleX = x;
                group.sampleY = y;
                group.sampleZ = z;
                byType.put(typeName, group);
                this.entityGroupCount++;
            }
            group.add(mainThread, nanos);

            if (nanos >= HEAVY_ENTITY_THRESHOLD_NANOS) {
                Long2ObjectOpenHashMap<DualStat> heavyMap = this.heavyEntitiesByWorld
                    .computeIfAbsent(worldId, k -> new Long2ObjectOpenHashMap<>(64));
                DualStat heavy = heavyMap.get(entityId);
                if (heavy == null && this.heavyEntityCount < MAX_HEAVY_ENTITIES_PER_THREAD) {
                    heavy = new DualStat(typeName);
                    heavyMap.put(entityId, heavy);
                    this.heavyEntityCount++;
                }
                if (heavy != null) {
                    heavy.sampleX = x;
                    heavy.sampleY = y;
                    heavy.sampleZ = z;
                    heavy.add(mainThread, nanos);
                }
            }
        }

        synchronized void recordPhase(Phase phase, boolean mainThread, long nanos) {
            int idx = phase.ordinal();
            if (mainThread) {
                this.phaseMain[idx] += nanos;
                this.tickMainAccum[idx] += nanos;
            } else {
                this.phaseWorker[idx] += nanos;
                if (nanos > this.phaseMaxWorker[idx]) {
                    this.phaseMaxWorker[idx] = nanos;
                }
            }
        }

        synchronized void flushMainTickPeaks() {
            for (int i = 0; i < this.tickMainAccum.length; i++) {
                long acc = this.tickMainAccum[i];
                if (acc > this.phaseMaxMain[i]) {
                    this.phaseMaxMain[i] = acc;
                }
                this.tickMainAccum[i] = 0L;
            }
        }

        synchronized void clear() {
            this.inBe = false;
            this.inEntity = false;
            this.beByWorld.clear();
            this.entityGroupsByWorld.clear();
            this.heavyEntitiesByWorld.clear();
            this.lastBeWorld = null;
            this.lastBeMap = null;
            this.lastEntityWorld = null;
            this.lastEntityMap = null;
            this.beKeyCount = 0;
            this.entityGroupCount = 0;
            this.heavyEntityCount = 0;
            this.beOverflowCalls = 0L;
            this.entityOverflowCalls = 0L;
            Arrays.fill(this.phaseMain, 0L);
            Arrays.fill(this.phaseWorker, 0L);
            Arrays.fill(this.phaseMaxMain, 0L);
            Arrays.fill(this.phaseMaxWorker, 0L);
            Arrays.fill(this.tickMainAccum, 0L);
        }
    }

    private static final class ActiveSession {
        final int sessionId;
        final String initiator;
        final int durationSeconds;
        final int targetTicks;
        final long startedAtMs;
        final long deadlineMs;
        final CopyOnWriteArrayList<ThreadCollector> collectors = new CopyOnWriteArrayList<>();
        final List<Consumer<PerfSnapshot>> listeners = new CopyOnWriteArrayList<>();
        long[] tickWallNanos;
        int tickCount;

        ActiveSession(int sessionId, String initiator, int durationSeconds, long startedAtMs) {
            this.sessionId = sessionId;
            this.initiator = initiator;
            this.durationSeconds = durationSeconds;
            this.targetTicks = Math.max(1, durationSeconds * 20);
            this.startedAtMs = startedAtMs;
            this.deadlineMs = startedAtMs + durationSeconds * 1000L;
            this.tickWallNanos = new long[this.targetTicks + 16];
        }

        void recordTickWall(long nanos) {
            if (this.tickCount >= this.tickWallNanos.length) {
                this.tickWallNanos = Arrays.copyOf(this.tickWallNanos, this.tickWallNanos.length * 2);
            }
            this.tickWallNanos[this.tickCount++] = Math.max(0L, nanos);
        }
    }

    private static final Object CONTROL_LOCK = new Object();
    private static final ThreadLocal<ThreadCollector> LOCAL = ThreadLocal.withInitial(ThreadCollector::new);
    private static final ConcurrentHashMap<ResourceKey<Level>, String> WORLD_ID_CACHE = new ConcurrentHashMap<>(8);
    private static final ConcurrentHashMap<EntityType<?>, String> ENTITY_TYPE_CACHE = new ConcurrentHashMap<>(128);

    private static volatile boolean active;
    private static volatile int currentSessionId;
    @Nullable
    private static volatile ActiveSession currentSession;
    @Nullable
    private static volatile PerfSnapshot latestSnapshot;
    @Nullable
    private static volatile Thread serverThread;
    private static volatile long lastCompletedAtMs;
    private static volatile long cooldownMs = DEFAULT_COOLDOWN_MS;
    private static int nextSessionSeq;

    private PrtsPerfSampler() {
    }

    public static boolean isActive() {
        return active;
    }

    public static long beginSample() {
        return active ? System.nanoTime() : 0L;
    }

    public static void setCooldownMs(long ms) {
        cooldownMs = Math.max(0L, ms);
    }

    public static void onServerTickStart(Thread thread) {
        if (thread != null) {
            serverThread = thread;
        }
    }

    public static boolean isMainThread() {
        Thread main = serverThread;
        return main == null || Thread.currentThread() == main;
    }

    /** Returns a cached dimension id string without per-tick allocation. */
    public static String worldIdOf(@Nullable Level level) {
        if (level == null) {
            return "unknown";
        }
        ResourceKey<Level> key = level.dimension();
        String cached = WORLD_ID_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        String resolved = key.location().toString();
        WORLD_ID_CACHE.putIfAbsent(key, resolved);
        return resolved;
    }

    /** Returns a cached registry id for an entity's type without per-tick allocation. */
    public static String entityTypeName(Entity entity) {
        EntityType<?> type = entity.getType();
        String cached = ENTITY_TYPE_CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        String resolved = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        ENTITY_TYPE_CACHE.putIfAbsent(type, resolved);
        return resolved;
    }

    /** Runs a block entity ticker and records its duration when a profiling window is active. */
    public static void runTicker(@Nullable Level level, TickingBlockEntity ticker) {
        if (!active) {
            ticker.tick();
            return;
        }
        runTicker(level != null ? worldIdOf(level) : "unknown", ticker);
    }

    /** Runs a block entity ticker using a pre-resolved dimension id when a profiling window is active. */
    public static void runTicker(@Nullable String worldId, TickingBlockEntity ticker) {
        if (!active) {
            ticker.tick();
            return;
        }
        boolean outer = enterBlockEntity();
        long start = outer ? System.nanoTime() : 0L;
        try {
            ticker.tick();
        } finally {
            BlockPos pos = ticker.getPos();
            long posLong = pos != null ? pos.asLong() : 0L;
            String type = ticker.getType();
            exitBlockEntity(outer, worldId != null ? worldId : "unknown", posLong,
                type != null ? type : "unknown", start);
        }
    }

    /** Runs an entity tick and records its duration when a profiling window is active. */
    public static void runEntityTick(@Nullable Level level, Entity entity) {
        if (!active) {
            entity.tick();
            return;
        }
        boolean outer = enterEntity();
        long start = outer ? System.nanoTime() : 0L;
        try {
            entity.tick();
        } finally {
            String worldId = level != null ? worldIdOf(level) : worldIdOf(entity.level());
            exitEntity(outer, worldId, entity.getBlockX(), entity.getBlockY(), entity.getBlockZ(),
                entity.getId(), entityTypeName(entity), start);
        }
    }

    /** Enters a re-entrancy guard for a block entity tick; returns {@code true} for the outermost frame. */
    public static boolean enterBlockEntity() {
        if (!active) {
            return false;
        }
        ThreadCollector c = collectorForCurrentSession();
        if (c == null || c.inBe) {
            return false;
        }
        c.inBe = true;
        return true;
    }

    /** Leaves a block entity tick frame and records duration when {@code outermost} is {@code true}. */
    public static void exitBlockEntity(boolean outermost, String worldId, long posLong,
                                       String typeName, long startNanos) {
        if (!outermost) {
            return;
        }
        ThreadCollector c = LOCAL.get();
        c.inBe = false;
        if (startNanos == 0L || !active || worldId == null || typeName == null) {
            return;
        }
        long elapsed = System.nanoTime() - startNanos;
        if (elapsed < 0L) {
            return;
        }
        ActiveSession session = currentSession;
        if (session == null || c.sessionId != session.sessionId) {
            return;
        }
        boolean main = isMainThread();
        c.recordBe(worldId, posLong, typeName, main, elapsed);
        if (!main) {
            c.recordPhase(Phase.BLOCK_ENTITY, false, elapsed);
        }
    }

    /** Enters a re-entrancy guard for an entity tick; returns {@code true} for the outermost frame. */
    public static boolean enterEntity() {
        if (!active) {
            return false;
        }
        ThreadCollector c = collectorForCurrentSession();
        if (c == null || c.inEntity) {
            return false;
        }
        c.inEntity = true;
        return true;
    }

    /** Leaves an entity tick frame and records duration when {@code outermost} is {@code true}. */
    public static void exitEntity(boolean outermost, String worldId, int x, int y, int z,
                                  int entityId, String typeName, long startNanos) {
        if (!outermost) {
            return;
        }
        ThreadCollector c = LOCAL.get();
        c.inEntity = false;
        if (startNanos == 0L || !active || worldId == null || typeName == null) {
            return;
        }
        long elapsed = System.nanoTime() - startNanos;
        if (elapsed < 0L) {
            return;
        }
        ActiveSession session = currentSession;
        if (session == null || c.sessionId != session.sessionId) {
            return;
        }
        long chunkLong = ChunkPos.asLong(x >> 4, z >> 4);
        boolean main = isMainThread();
        c.recordEntity(worldId, chunkLong, x, y, z, entityId, typeName, main, elapsed);
        c.recordPhase(Phase.ENTITY, main, elapsed);
    }

    /** Records an entity duration directly without re-entrancy nesting (used when outer guard is not needed). */
    public static void recordEntityDirect(String worldId, int x, int y, int z, int entityId,
                                          String typeName, long durationNanos) {
        if (!active || durationNanos < 0L || worldId == null || typeName == null) {
            return;
        }
        ThreadCollector c = collectorForCurrentSession();
        if (c == null) {
            return;
        }
        long chunkLong = ChunkPos.asLong(x >> 4, z >> 4);
        c.recordEntity(worldId, chunkLong, x, y, z, entityId, typeName, isMainThread(), durationNanos);
    }

    /** Records a block entity duration directly. */
    public static void recordBlockEntityDirect(String worldId, long posLong, String typeName,
                                               long durationNanos) {
        if (!active || durationNanos < 0L || worldId == null || typeName == null) {
            return;
        }
        ThreadCollector c = collectorForCurrentSession();
        if (c == null) {
            return;
        }
        c.recordBe(worldId, posLong, typeName, isMainThread(), durationNanos);
    }

    /** Records a tick phase duration on the current thread's lane. */
    public static void recordPhase(Phase phase, long durationNanos) {
        if (!active || durationNanos < 0L || phase == null) {
            return;
        }
        ThreadCollector c = collectorForCurrentSession();
        if (c == null) {
            return;
        }
        c.recordPhase(phase, isMainThread(), durationNanos);
    }

    @Nullable
    private static ThreadCollector collectorForCurrentSession() {
        ActiveSession session = currentSession;
        if (session == null || !active) {
            return null;
        }
        ThreadCollector c = LOCAL.get();
        if (c.sessionId != session.sessionId) {
            // Allocate a fresh collector per session so completed collectors remain immutable during async merge.
            c = new ThreadCollector();
            c.sessionId = session.sessionId;
            LOCAL.set(c);
            session.collectors.add(c);
        }
        return c;
    }

    /** Starts a new profiling session or reports why a new session could not start. */
    public static StartOutcome startSession(int requestedSeconds, String initiator,
                                            boolean bypassCooldown,
                                            @Nullable Consumer<PerfSnapshot> onComplete) {
        int clamped = Math.max(MIN_DURATION_SECONDS, Math.min(MAX_DURATION_SECONDS, requestedSeconds));
        long now = System.currentTimeMillis();
        synchronized (CONTROL_LOCK) {
            ActiveSession running = currentSession;
            if (active && running != null) {
                if (onComplete != null) {
                    running.listeners.add(onComplete);
                }
                int rem = (int) Math.max(1L, (running.deadlineMs - now + 999L) / 1000L);
                return new StartOutcome(StartStatus.ALREADY_RUNNING, running.durationSeconds, rem,
                    running.initiator);
            }
            if (!bypassCooldown && lastCompletedAtMs > 0L) {
                long elapsed = now - lastCompletedAtMs;
                if (elapsed < cooldownMs) {
                    int rem = (int) Math.max(1L, (cooldownMs - elapsed + 999L) / 1000L);
                    return new StartOutcome(StartStatus.COOLDOWN, clamped, rem, "");
                }
            }
            int sid = ++nextSessionSeq;
            ActiveSession session = new ActiveSession(sid,
                initiator == null || initiator.isBlank() ? "Console" : initiator, clamped, now);
            if (onComplete != null) {
                session.listeners.add(onComplete);
            }
            currentSession = session;
            currentSessionId = sid;
            active = true;
            return new StartOutcome(StartStatus.STARTED, clamped, clamped, session.initiator);
        }
    }

    /** Stops an active session early and discards partial data. */
    public static boolean abortSession() {
        List<ThreadCollector> toClear;
        synchronized (CONTROL_LOCK) {
            if (!active || currentSession == null) {
                return false;
            }
            toClear = new ArrayList<>(currentSession.collectors);
            active = false;
            currentSession = null;
            currentSessionId = 0;
        }
        for (ThreadCollector c : toClear) {
            c.clear();
        }
        return true;
    }

    /** Advances tick accounting at the end of a server tick and finalizes expired sessions. */
    public static void onServerTickEnd(long tickWallNanos, @Nullable Consumer<Runnable> hostExecutor) {
        if (!active) {
            return;
        }
        ActiveSession finished = null;
        synchronized (CONTROL_LOCK) {
            ActiveSession session = currentSession;
            if (!active || session == null) {
                return;
            }
            ThreadCollector local = LOCAL.get();
            if (local.sessionId == session.sessionId) {
                local.flushMainTickPeaks();
            }
            session.recordTickWall(tickWallNanos);
            long now = System.currentTimeMillis();
            if (session.tickCount >= session.targetTicks || now >= session.deadlineMs) {
                active = false;
                currentSession = null;
                currentSessionId = 0;
                lastCompletedAtMs = now;
                finished = session;
            }
        }
        if (finished != null) {
            final ActiveSession completed = finished;
            final long completedAt = System.currentTimeMillis();
            final List<ThreadCollector> detached = new ArrayList<>(completed.collectors);
            final long[] ticksCopy = Arrays.copyOf(completed.tickWallNanos, completed.tickCount);
            if (hostExecutor == null) {
                PerfSnapshot snap = aggregate(completed, completedAt, detached, ticksCopy);
                latestSnapshot = snap;
                notifyListeners(completed.listeners, snap);
            } else {
                CompletableFuture.runAsync(() -> {
                    try {
                        PerfSnapshot snap = aggregate(completed, completedAt, detached, ticksCopy);
                        latestSnapshot = snap;
                        hostExecutor.accept(() -> notifyListeners(completed.listeners, snap));
                    } catch (Throwable t) {
                        LOGGER.error("Failed to aggregate PRTS perf snapshot", t);
                    }
                });
            }
        }
    }

    private static void notifyListeners(List<Consumer<PerfSnapshot>> listeners, PerfSnapshot snap) {
        for (Consumer<PerfSnapshot> listener : listeners) {
            try {
                listener.accept(snap);
            } catch (Throwable ignored) {
            }
        }
    }

    @Nullable
    public static PerfSnapshot latestSnapshot() {
        return latestSnapshot;
    }

    public static int remainingSeconds() {
        ActiveSession running = currentSession;
        if (!active || running == null) {
            return 0;
        }
        return (int) Math.max(1L, (running.deadlineMs - System.currentTimeMillis() + 999L) / 1000L);
    }

    public static int cooldownRemainingSeconds() {
        if (lastCompletedAtMs <= 0L) {
            return 0;
        }
        long rem = cooldownMs - (System.currentTimeMillis() - lastCompletedAtMs);
        return rem > 0L ? (int) ((rem + 999L) / 1000L) : 0;
    }

    /** Clears all static state; intended for unit tests only. */
    public static void resetForTests() {
        List<ThreadCollector> toClear = null;
        synchronized (CONTROL_LOCK) {
            if (currentSession != null) {
                toClear = new ArrayList<>(currentSession.collectors);
            }
            active = false;
            currentSession = null;
            currentSessionId = 0;
            latestSnapshot = null;
            lastCompletedAtMs = 0L;
            cooldownMs = DEFAULT_COOLDOWN_MS;
            serverThread = null;
        }
        if (toClear != null) {
            for (ThreadCollector c : toClear) {
                c.clear();
            }
        }
        LOCAL.remove();
    }

    private static PerfSnapshot aggregate(ActiveSession session, long completedAtMs,
                                          List<ThreadCollector> collectors, long[] tickWalls) {
        int sampledTicks = Math.max(1, tickWalls.length);
        double elapsedSec = Math.max(0.05, (completedAtMs - session.startedAtMs) / 1000.0);
        double tps = Math.min(20.0, sampledTicks / elapsedSec);

        long totalTickWall = 0L;
        for (long w : tickWalls) {
            totalTickWall += w;
        }
        double avgMspt = (totalTickWall / 1_000_000.0) / sampledTicks;
        Arrays.sort(tickWalls);
        double p95Mspt = tickWalls.length == 0 ? 0.0
            : tickWalls[Math.min(tickWalls.length - 1, (int) (tickWalls.length * 0.95))] / 1_000_000.0;
        double maxMspt = tickWalls.length == 0 ? 0.0 : tickWalls[tickWalls.length - 1] / 1_000_000.0;

        int phaseLen = Phase.values().length;
        long[] pMain = new long[phaseLen];
        long[] pWorker = new long[phaseLen];
        long[] pMaxMain = new long[phaseLen];
        long[] pMaxWorker = new long[phaseLen];

        Map<String, Long2ObjectOpenHashMap<DualStat>> mergedBe = new HashMap<>();
        Map<String, Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>>> mergedEntities =
            new HashMap<>();
        Map<String, Long2ObjectOpenHashMap<DualStat>> mergedHeavy = new HashMap<>();
        long overflowBe = 0L;
        long overflowEnt = 0L;

        for (ThreadCollector c : collectors) {
            synchronized (c) {
                if (c.sessionId != session.sessionId) {
                    continue;
                }
                c.flushMainTickPeaks();
                overflowBe += c.beOverflowCalls;
                overflowEnt += c.entityOverflowCalls;
                for (int i = 0; i < phaseLen; i++) {
                    pMain[i] += c.phaseMain[i];
                    pWorker[i] += c.phaseWorker[i];
                    if (c.phaseMaxMain[i] > pMaxMain[i]) {
                        pMaxMain[i] = c.phaseMaxMain[i];
                    }
                    if (c.phaseMaxWorker[i] > pMaxWorker[i]) {
                        pMaxWorker[i] = c.phaseMaxWorker[i];
                    }
                }
                for (Map.Entry<String, Long2ObjectOpenHashMap<DualStat>> we : c.beByWorld.entrySet()) {
                    Long2ObjectOpenHashMap<DualStat> target = mergedBe.computeIfAbsent(
                        we.getKey(), k -> new Long2ObjectOpenHashMap<>(we.getValue().size()));
                    for (Long2ObjectMap.Entry<DualStat> e : we.getValue().long2ObjectEntrySet()) {
                        mergeStat(target, e.getLongKey(), e.getValue());
                    }
                }
                for (Map.Entry<String, Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>>> we
                        : c.entityGroupsByWorld.entrySet()) {
                    Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>> targetChunks =
                        mergedEntities.computeIfAbsent(we.getKey(), k -> new Long2ObjectOpenHashMap<>());
                    for (Long2ObjectMap.Entry<Object2ObjectOpenHashMap<String, DualStat>> ce
                            : we.getValue().long2ObjectEntrySet()) {
                        Object2ObjectOpenHashMap<String, DualStat> targetTypes = targetChunks.get(ce.getLongKey());
                        if (targetTypes == null) {
                            targetTypes = new Object2ObjectOpenHashMap<>(ce.getValue().size());
                            targetChunks.put(ce.getLongKey(), targetTypes);
                        }
                        for (Object2ObjectMap.Entry<String, DualStat> te : ce.getValue().object2ObjectEntrySet()) {
                            DualStat dst = targetTypes.get(te.getKey());
                            DualStat src = te.getValue();
                            if (dst == null) {
                                dst = new DualStat(src.typeName);
                                dst.sampleX = src.sampleX;
                                dst.sampleY = src.sampleY;
                                dst.sampleZ = src.sampleZ;
                                targetTypes.put(te.getKey(), dst);
                            }
                            dst.mainNanos += src.mainNanos;
                            dst.workerNanos += src.workerNanos;
                            dst.calls += src.calls;
                            if (src.maxNanos > dst.maxNanos) {
                                dst.maxNanos = src.maxNanos;
                            }
                        }
                    }
                }
                for (Map.Entry<String, Long2ObjectOpenHashMap<DualStat>> we : c.heavyEntitiesByWorld.entrySet()) {
                    Long2ObjectOpenHashMap<DualStat> target = mergedHeavy.computeIfAbsent(
                        we.getKey(), k -> new Long2ObjectOpenHashMap<>(we.getValue().size()));
                    for (Long2ObjectMap.Entry<DualStat> e : we.getValue().long2ObjectEntrySet()) {
                        mergeStat(target, e.getLongKey(), e.getValue());
                    }
                }
                c.clear();
            }
        }

        List<PhaseEntry> phases = new ArrayList<>(phaseLen);
        for (Phase p : Phase.values()) {
            int i = p.ordinal();
            phases.add(new PhaseEntry(p, pMain[i], pWorker[i], pMaxMain[i], pMaxWorker[i]));
        }

        // Build per-chunk and per-type rollups alongside flat lists.
        Map<String, Long2ObjectOpenHashMap<ChunkAccum>> chunkAccums = new HashMap<>();
        Map<String, TypeAccum> typeAccums = new HashMap<>();

        List<BlockEntry> blocks = new ArrayList<>();
        for (Map.Entry<String, Long2ObjectOpenHashMap<DualStat>> we : mergedBe.entrySet()) {
            String world = we.getKey();
            Long2ObjectOpenHashMap<ChunkAccum> worldChunks = chunkAccums.computeIfAbsent(
                world, k -> new Long2ObjectOpenHashMap<>());
            for (Long2ObjectMap.Entry<DualStat> e : we.getValue().long2ObjectEntrySet()) {
                long posLong = e.getLongKey();
                int x = BlockPos.getX(posLong);
                int y = BlockPos.getY(posLong);
                int z = BlockPos.getZ(posLong);
                DualStat s = e.getValue();
                blocks.add(new BlockEntry(world, x, y, z, s.typeName,
                    s.mainNanos, s.workerNanos, s.calls, s.maxNanos));

                long chunkKey = ChunkPos.asLong(x >> 4, z >> 4);
                ChunkAccum ca = worldChunks.get(chunkKey);
                if (ca == null) {
                    ca = new ChunkAccum();
                    worldChunks.put(chunkKey, ca);
                }
                ca.addBe(s.typeName, s.mainNanos, s.workerNanos);

                TypeAccum ta = typeAccums.computeIfAbsent("BE:" + s.typeName,
                    k -> new TypeAccum("BE", s.typeName));
                ta.add(s.mainNanos, s.workerNanos, s.calls, s.maxNanos, 1);
            }
        }

        List<EntityGroupEntry> entityGroups = new ArrayList<>();
        for (Map.Entry<String, Long2ObjectOpenHashMap<Object2ObjectOpenHashMap<String, DualStat>>> we
                : mergedEntities.entrySet()) {
            String world = we.getKey();
            Long2ObjectOpenHashMap<ChunkAccum> worldChunks = chunkAccums.computeIfAbsent(
                world, k -> new Long2ObjectOpenHashMap<>());
            for (Long2ObjectMap.Entry<Object2ObjectOpenHashMap<String, DualStat>> ce
                    : we.getValue().long2ObjectEntrySet()) {
                long chunkKey = ce.getLongKey();
                int cx = ChunkPos.getX(chunkKey);
                int cz = ChunkPos.getZ(chunkKey);
                ChunkAccum ca = worldChunks.get(chunkKey);
                if (ca == null) {
                    ca = new ChunkAccum();
                    worldChunks.put(chunkKey, ca);
                }
                for (DualStat s : ce.getValue().values()) {
                    entityGroups.add(new EntityGroupEntry(world, cx, cz, s.sampleX, s.sampleY, s.sampleZ,
                        s.typeName, s.mainNanos, s.workerNanos, s.calls, s.maxNanos));
                    ca.addEntityGroup(s.typeName, s.mainNanos, s.workerNanos, s.calls);
                    TypeAccum ta = typeAccums.computeIfAbsent("ENT:" + s.typeName,
                        k -> new TypeAccum("Entity", s.typeName));
                    ta.add(s.mainNanos, s.workerNanos, s.calls, s.maxNanos, 1);
                }
            }
        }

        List<HeavyEntityEntry> heavyEntities = new ArrayList<>();
        for (Map.Entry<String, Long2ObjectOpenHashMap<DualStat>> we : mergedHeavy.entrySet()) {
            String world = we.getKey();
            for (Long2ObjectMap.Entry<DualStat> e : we.getValue().long2ObjectEntrySet()) {
                DualStat s = e.getValue();
                heavyEntities.add(new HeavyEntityEntry(world, (int) e.getLongKey(),
                    s.sampleX, s.sampleY, s.sampleZ, s.typeName,
                    s.mainNanos, s.workerNanos, s.calls, s.maxNanos));
            }
        }

        List<ChunkEntry> chunks = new ArrayList<>();
        for (Map.Entry<String, Long2ObjectOpenHashMap<ChunkAccum>> we : chunkAccums.entrySet()) {
            String world = we.getKey();
            for (Long2ObjectMap.Entry<ChunkAccum> ce : we.getValue().long2ObjectEntrySet()) {
                long chunkKey = ce.getLongKey();
                ChunkAccum ca = ce.getValue();
                chunks.add(new ChunkEntry(world, ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey),
                    ca.mainNanos, ca.workerNanos, ca.beCount, ca.entityCalls / (double) sampledTicks,
                    ca.topContributor == null ? "-" : ca.topContributor));
            }
        }

        List<TypeEntry> types = new ArrayList<>(typeAccums.size());
        for (TypeAccum ta : typeAccums.values()) {
            types.add(new TypeEntry(ta.category, ta.typeName, ta.mainNanos, ta.workerNanos,
                ta.calls, ta.uniqueLocations, ta.maxNanos));
        }

        // Keep top entries across both main and worker lanes so switching sort order never drops hotspots.
        List<BlockEntry> topBlocks = keepDualTop(blocks, MAX_SNAPSHOT_BLOCKS,
            Comparator.comparingLong(BlockEntry::mainNanos).reversed(),
            Comparator.comparingLong(BlockEntry::workerNanos).reversed());
        List<ChunkEntry> topChunks = keepDualTop(chunks, MAX_SNAPSHOT_CHUNKS,
            Comparator.comparingLong(ChunkEntry::mainNanos).reversed(),
            Comparator.comparingLong(ChunkEntry::workerNanos).reversed());
        List<EntityGroupEntry> topEntityGroups = keepDualTop(entityGroups, MAX_SNAPSHOT_ENTITY_GROUPS,
            Comparator.comparingLong(EntityGroupEntry::mainNanos).reversed(),
            Comparator.comparingLong(EntityGroupEntry::workerNanos).reversed());
        List<HeavyEntityEntry> topHeavy = keepDualTop(heavyEntities, MAX_SNAPSHOT_HEAVY_ENTITIES,
            Comparator.comparingLong(HeavyEntityEntry::mainNanos).reversed(),
            Comparator.comparingLong(HeavyEntityEntry::workerNanos).reversed());
        List<TypeEntry> topTypes = keepDualTop(types, MAX_SNAPSHOT_TYPES,
            Comparator.comparingLong(TypeEntry::mainNanos).reversed(),
            Comparator.comparingLong(TypeEntry::workerNanos).reversed());

        return new PerfSnapshot(session.sessionId, session.initiator, session.startedAtMs, completedAtMs,
            sampledTicks, tps, avgMspt, p95Mspt, maxMspt,
            List.copyOf(phases), topChunks, topBlocks, topEntityGroups, topHeavy, topTypes,
            overflowBe, overflowEnt);
    }

    private static <T> List<T> keepDualTop(List<T> all, int cap, Comparator<T> mainCmp,
                                           Comparator<T> workerCmp) {
        if (all.size() <= cap) {
            all.sort(mainCmp);
            return List.copyOf(all);
        }
        int half = cap / 2;
        List<T> byMain = new ArrayList<>(all);
        byMain.sort(mainCmp);
        List<T> byWorker = new ArrayList<>(all);
        byWorker.sort(workerCmp);
        java.util.LinkedHashSet<T> merged = new java.util.LinkedHashSet<>(cap);
        for (int i = 0; i < half && i < byMain.size(); i++) {
            merged.add(byMain.get(i));
        }
        for (int i = 0; i < half && i < byWorker.size(); i++) {
            merged.add(byWorker.get(i));
        }
        for (int i = half; merged.size() < cap && i < byMain.size(); i++) {
            merged.add(byMain.get(i));
        }
        List<T> result = new ArrayList<>(merged);
        result.sort(mainCmp);
        return List.copyOf(result);
    }

    private static void mergeStat(Long2ObjectOpenHashMap<DualStat> target, long key, DualStat src) {
        DualStat dst = target.get(key);
        if (dst == null) {
            dst = new DualStat(src.typeName);
            dst.sampleX = src.sampleX;
            dst.sampleY = src.sampleY;
            dst.sampleZ = src.sampleZ;
            target.put(key, dst);
        }
        dst.mainNanos += src.mainNanos;
        dst.workerNanos += src.workerNanos;
        dst.calls += src.calls;
        if (src.maxNanos > dst.maxNanos) {
            dst.maxNanos = src.maxNanos;
        }
    }

    private static final class ChunkAccum {
        long mainNanos;
        long workerNanos;
        int beCount;
        long entityCalls;
        long topScore;
        @Nullable String topContributor;

        void addBe(String type, long main, long worker) {
            this.mainNanos += main;
            this.workerNanos += worker;
            this.beCount++;
            long score = main + worker;
            if (score > this.topScore) {
                this.topScore = score;
                this.topContributor = type;
            }
        }

        void addEntityGroup(String type, long main, long worker, long calls) {
            this.mainNanos += main;
            this.workerNanos += worker;
            this.entityCalls += calls;
            long score = main + worker;
            if (score > this.topScore) {
                this.topScore = score;
                this.topContributor = type;
            }
        }
    }

    private static final class TypeAccum {
        final String category;
        final String typeName;
        long mainNanos;
        long workerNanos;
        long calls;
        int uniqueLocations;
        long maxNanos;

        TypeAccum(String category, String typeName) {
            this.category = category;
            this.typeName = typeName;
        }

        void add(long main, long worker, long calls, long max, int locs) {
            this.mainNanos += main;
            this.workerNanos += worker;
            this.calls += calls;
            this.uniqueLocations += locs;
            if (max > this.maxNanos) {
                this.maxNanos = max;
            }
        }
    }
}
