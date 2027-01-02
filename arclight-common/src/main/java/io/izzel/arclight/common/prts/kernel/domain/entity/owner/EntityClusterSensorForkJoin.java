/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.fixes.nativepath.PrtsBrainSensorsAccessor;
import io.izzel.arclight.common.prts.fixes.nativepath.PrtsSensorTickAccessor;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModTopologyWaveRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.sensing.AdultSensor;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.ai.sensing.PlayerSensor;
import net.minecraft.world.entity.ai.sensing.SecondaryPoiSensor;
import net.minecraft.world.entity.ai.sensing.Sensor;
import net.minecraft.world.entity.ai.sensing.SensorType;
import net.minecraft.world.entity.ai.sensing.VillagerBabiesSensor;
import net.minecraft.world.entity.ai.sensing.VillagerHostilesSensor;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/**
 * Whitelisted intra-island S-Native Fork-Join pre-ticking for dense entity clusters and static
 * Create SeatEntity passenger halls. Runs strictly whitelisted read-only {@link Brain} sensors
 * (never touching level RNG, PathNavigation, or expiring memories, and writing only private
 * non-expiring memories on each entity's own Brain) in parallel across idle {@link WorkerPool}
 * workers before deterministic single-owner Phase 2 entity commit. Enters {@link OwnerBodyMarker}
 * so profiler accesses remain inactive, restores {@code timeToTick} on fault, and sets
 * {@code scanRate + 1} on success so Phase 2 preserves exact vanilla tick cadence.
 */
public final class EntityClusterSensorForkJoin {

    /** Optional hook implemented by entity-backed {@link ModTopologyWaveRuntime.WorkUnit} actions. */
    public interface EntityBackedAction {
        ServerLevel prts$level();

        Entity prts$entity();

        boolean prts$workerPreNeeded();
    }

    private static final String CREATE_SEAT_ENTITY_CLASS =
        "com.simibubi.create.content.contraptions.actors.seat.SeatEntity";
    private static final String CREATE_SEAT_BLOCK_CLASS =
        "com.simibubi.create.content.contraptions.actors.seat.SeatBlock";
    private static final String GUARD_VILLAGER_CLASS =
        "tallestegg.guardvillagers.common.entities.Guard";

    private static final int MIN_VANILLA_CLUSTER_SIZE = 12;
    private static final int MIN_MOD_BATCH_SIZE = 8;
    private static final int MIN_DUE_ENTITIES_TO_FORK = 4;

    private static final AtomicLong FORK_JOIN_BATCHES = new AtomicLong();
    private static final AtomicLong FORK_JOIN_ENTITIES = new AtomicLong();

    private static final ClassValue<Boolean> WHITELISTED_LIVING_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!LivingEntity.class.isAssignableFrom(type) || Player.class.isAssignableFrom(type)) {
                return Boolean.FALSE;
            }
            String name = type.getName();
            if (name.startsWith("net.minecraft.")) {
                return Boolean.TRUE;
            }
            return GUARD_VILLAGER_CLASS.equals(name) ? Boolean.TRUE : Boolean.FALSE;
        }
    };

    private static final ClassValue<Boolean> CREATE_SEAT_BLOCK_CLASS_CACHE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                if (CREATE_SEAT_BLOCK_CLASS.equals(c.getName())) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
    };

    private static final ClassValue<Boolean> READ_ONLY_SENSOR_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            // Exact classes only: strictly read-only world/entity queries writing only non-expiring
            // private memories, never touching level RNG, PathNavigation, or shared profiler state.
            return (type == NearestLivingEntitySensor.class
                || type == PlayerSensor.class
                || type == NearestItemSensor.class
                || type == SecondaryPoiSensor.class
                || type == VillagerHostilesSensor.class
                || type == VillagerBabiesSensor.class
                || type == AdultSensor.class) ? Boolean.TRUE : Boolean.FALSE;
        }
    };

    // Fail-closed until NeoForge installs a live ListenerList check for LivingVisibilityEvent.
    private static volatile BooleanSupplier LIVING_VISIBILITY_LISTENER_PROBE = () -> true;

    private EntityClusterSensorForkJoin() {
    }

    /** Installs a live NeoForge {@code LivingVisibilityEvent} listener probe (fail-closed default true). */
    public static void installLivingVisibilityListenerProbe(BooleanSupplier probe) {
        LIVING_VISIBILITY_LISTENER_PROBE = probe == null ? () -> true : probe;
    }

    /** Returns true when {@code type} is an exact whitelisted read-only Brain sensor class. */
    public static boolean isWhitelistedReadOnlySensor(Class<?> type) {
        return type != null && READ_ONLY_SENSOR_CLASS.get(type);
    }

    /** Returns true when {@code sensorType} is safe to pre-tick off-owner for {@code livingType}. */
    public static boolean isWhitelistedReadOnlySensorFor(Class<?> sensorType, Class<?> livingType) {
        if (sensorType == null || !READ_ONLY_SENSOR_CLASS.get(sensorType)) {
            return false;
        }
        // NearestItemSensor invokes Mob.wantsToPickUp, which fires EntityMobGriefingEvent on
        // Piglin/Allay; restrict it to Villager whose wantsToPickUp is pure read-only.
        if (sensorType == NearestItemSensor.class) {
            return livingType != null
                && net.minecraft.world.entity.npc.Villager.class.isAssignableFrom(livingType);
        }
        // Sensors invoking TargetingConditions.test call LivingEntity.getVisibilityPercent, which
        // posts NeoForge LivingVisibilityEvent; skip them off-host whenever any listener is present.
        if (sensorType == PlayerSensor.class
                || sensorType == VillagerHostilesSensor.class
                || sensorType == VillagerBabiesSensor.class
                || sensorType == AdultSensor.class) {
            return !LIVING_VISIBILITY_LISTENER_PROBE.getAsBoolean();
        }
        return true;
    }

    /** Returns the whitelisted active AI LivingEntity represented by {@code entity} (unwrapping
     * stationary Create SeatEntity passengers when a SeatBlock is still present underneath and
     * no external EntityTickEvent.Pre listener could cancel the passenger), or null if ineligible. */
    public static LivingEntity unwrapWhitelistedLiving(Entity entity) {
        if (entity == null || entity.isRemoved() || !entity.isAlive()) {
            return null;
        }
        Entity candidate = entity;
        if (CREATE_SEAT_ENTITY_CLASS.equals(entity.getClass().getName())) {
            if (!ServerThreadOwnerPhase.isSoloPreListener()
                    || !entity.isVehicle() || !(entity.level() instanceof ServerLevel sl)) {
                return null;
            }
            net.minecraft.core.BlockPos seatPos = entity.blockPosition();
            net.minecraft.world.level.chunk.LevelChunk seatChunk =
                sl.getChunkSource().getChunkNow(seatPos.getX() >> 4, seatPos.getZ() >> 4);
            if (seatChunk == null || !CREATE_SEAT_BLOCK_CLASS_CACHE.get(
                    seatChunk.getBlockState(seatPos).getBlock().getClass())) {
                return null;
            }
            candidate = entity.getFirstPassenger();
            if (candidate == null || candidate.isRemoved() || !candidate.isAlive()
                    || candidate.getVehicle() != entity) {
                return null;
            }
        }
        if (!WHITELISTED_LIVING_CLASS.get(candidate.getClass())) {
            return null;
        }
        LivingEntity living = (LivingEntity) candidate;
        if (living.isSleeping() || living.isDeadOrDying()) {
            return null;
        }
        if (living instanceof Mob mob && (mob.isNoAi() || !mob.isEffectiveAi())) {
            return null;
        }
        return living;
    }

    /** Phase 1 parallel read-only sensor pre-tick for a dense vanilla entity conflict cluster.
     * Skipped when {@code workerPreNeeded} is true so canceled EntityTickEvent.Pre entities never
     * pre-run Brain sensors. */
    public static void preforkVanillaCluster(ServerLevel level, String worldId,
                                             Entity[] entities, int[] seats,
                                             boolean[] inactiveTickFlags,
                                             boolean workerPreNeeded) {
        if (level == null || workerPreNeeded || seats == null || seats.length < MIN_VANILLA_CLUSTER_SIZE) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        List<LivingEntity> due = null;
        for (int i = 0; i < seats.length; i++) {
            int seat = seats[i];
            if (inactiveTickFlags != null && inactiveTickFlags[seat]) {
                continue;
            }
            LivingEntity living = unwrapWhitelistedLiving(entities[seat]);
            if (living != null && hasDueReadOnlySensor(living)) {
                if (due == null) {
                    due = new ArrayList<>(Math.min(seats.length, 32));
                }
                due.add(living);
            }
        }
        if (due != null && due.size() >= MIN_DUE_ENTITIES_TO_FORK) {
            runParallelReadOnlySensors(pool, level, worldId, due);
        }
    }

    /** Phase 1 parallel read-only sensor pre-tick for a dense mod-entity island (e.g. Create SeatEntity halls). */
    public static void preforkWorkUnitBatch(String worldId, List<ModTopologyWaveRuntime.WorkUnit> units) {
        if (units == null || units.size() < MIN_MOD_BATCH_SIZE) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        ServerLevel level = null;
        List<LivingEntity> due = null;
        for (int i = 0, n = units.size(); i < n; i++) {
            if (!(units.get(i).action() instanceof EntityBackedAction backed)) {
                continue;
            }
            if (backed.prts$workerPreNeeded()) {
                return;
            }
            LivingEntity living = unwrapWhitelistedLiving(backed.prts$entity());
            if (living != null && hasDueReadOnlySensor(living)) {
                if (level == null) {
                    level = backed.prts$level();
                } else if (level != backed.prts$level()) {
                    return;
                }
                if (due == null) {
                    due = new ArrayList<>(Math.min(n, 32));
                }
                due.add(living);
            }
        }
        if (level != null && due != null && due.size() >= MIN_DUE_ENTITIES_TO_FORK) {
            runParallelReadOnlySensors(pool, level, worldId, due);
        }
    }

    /** Phase 1 parallel read-only sensor pre-tick for a dense chunk-DAG entity shard array. */
    public static void preforkWorkUnitArray(String worldId, ModTopologyWaveRuntime.WorkUnit[] units) {
        if (units == null || units.length < MIN_MOD_BATCH_SIZE) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (pool == null || !pool.accepting() || pool.count() < 2) {
            return;
        }
        ServerLevel level = null;
        List<LivingEntity> due = null;
        for (int i = 0; i < units.length; i++) {
            if (!(units[i].action() instanceof EntityBackedAction backed)) {
                continue;
            }
            if (backed.prts$workerPreNeeded()) {
                return;
            }
            LivingEntity living = unwrapWhitelistedLiving(backed.prts$entity());
            if (living != null && hasDueReadOnlySensor(living)) {
                if (level == null) {
                    level = backed.prts$level();
                } else if (level != backed.prts$level()) {
                    return;
                }
                if (due == null) {
                    due = new ArrayList<>(Math.min(units.length, 32));
                }
                due.add(living);
            }
        }
        if (level != null && due != null && due.size() >= MIN_DUE_ENTITIES_TO_FORK) {
            runParallelReadOnlySensors(pool, level, worldId, due);
        }
    }

    static boolean hasDueReadOnlySensor(LivingEntity living) {
        Brain<?> brain = living.getBrain();
        if (!(brain instanceof PrtsBrainSensorsAccessor brainAccess)) {
            return false;
        }
        Map<SensorType<? extends Sensor<?>>, Sensor<?>> sensors = brainAccess.prts$sensors();
        if (sensors == null || sensors.isEmpty()) {
            return false;
        }
        Class<?> livingClass = living.getClass();
        for (Sensor<?> sensor : sensors.values()) {
            if (sensor != null
                    && isWhitelistedReadOnlySensorFor(sensor.getClass(), livingClass)
                    && sensor instanceof PrtsSensorTickAccessor tickAccess
                    && tickAccess.prts$timeToTick() <= 1L) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void runDueReadOnlySensorsForEntity(ServerLevel level, LivingEntity living) {
        Brain<?> brain = living.getBrain();
        if (!(brain instanceof PrtsBrainSensorsAccessor brainAccess)) {
            return;
        }
        Map<SensorType<? extends Sensor<?>>, Sensor<?>> sensors = brainAccess.prts$sensors();
        if (sensors == null || sensors.isEmpty()) {
            return;
        }
        Class<?> livingClass = living.getClass();
        boolean clearedSensing = false;
        for (Sensor<?> rawSensor : sensors.values()) {
            if (rawSensor == null
                    || !isWhitelistedReadOnlySensorFor(rawSensor.getClass(), livingClass)
                    || !(rawSensor instanceof PrtsSensorTickAccessor tickAccess)) {
                continue;
            }
            long oldTime = tickAccess.prts$timeToTick();
            if (oldTime > 1L) {
                continue;
            }
            if (!clearedSensing && living instanceof Mob mob) {
                // Mirror Mob.serverAiStep() so Phase-1 sensors never read stale T-1 LOS caches.
                mob.getSensing().tick();
                clearedSensing = true;
            }
            try {
                ((Sensor) rawSensor).tick(level, living);
                // Sensor.tick reset timeToTick to scanRate; add 1 so Phase 2's Brain.tickSensors
                // decrements it to exact scanRate without running doTick a second time.
                tickAccess.prts$setTimeToTick((long) tickAccess.prts$scanRate() + 1L);
            } catch (Throwable ignored) {
                // Restore original countdown so Phase 2 executes this sensor normally on the owner.
                tickAccess.prts$setTimeToTick(oldTime);
            }
        }
    }

    private static void runParallelReadOnlySensors(WorkerPool pool, ServerLevel level,
                                                   String worldId, List<LivingEntity> due) {
        int count = due.size();
        int helpers = Math.min(pool.count(), Math.max(1, (count + 1) >>> 1));
        FORK_JOIN_BATCHES.incrementAndGet();
        FORK_JOIN_ENTITIES.addAndGet(count);
        try {
            pool.launchRanges(count, 2, helpers, (from, to) -> {
                WorkerPool.PrtsWorkerThread wt =
                    Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
                boolean priorDemand = wt != null && wt.chunkDemandActive;
                boolean enteredPermit = !OwnerUnitPermit.authorized();
                boolean enteredBody = !OwnerBodyMarker.active();
                if (enteredPermit) {
                    OwnerUnitPermit.enter(worldId);
                    OwnerUnitPermit.bindLease("entity-sensor-forkjoin:" + worldId);
                }
                if (enteredBody) {
                    OwnerBodyMarker.enter();
                }
                if (wt != null) {
                    wt.chunkDemandActive = true;
                }
                try {
                    for (int i = from; i < to; i++) {
                        LivingEntity living = due.get(i);
                        if (!living.isRemoved() && living.isAlive()) {
                            OwnerRandomContext.enter(level, living, "sensor");
                            try {
                                runDueReadOnlySensorsForEntity(level, living);
                            } finally {
                                OwnerRandomContext.exit();
                            }
                        }
                    }
                } finally {
                    if (wt != null) {
                        wt.chunkDemandActive = priorDemand;
                    }
                    if (enteredBody) {
                        OwnerBodyMarker.exit();
                    }
                    if (enteredPermit) {
                        OwnerUnitPermit.exit();
                    }
                }
            }).awaitAfter(null, true, null, 0L);
        } catch (CancellationException ignored) {
            // Any unexecuted entity still has timeToTick <= 1 and will run normally in Phase 2.
        }
    }

    public static long forkJoinBatches() {
        return FORK_JOIN_BATCHES.get();
    }

    public static long forkJoinEntities() {
        return FORK_JOIN_ENTITIES.get();
    }
}
