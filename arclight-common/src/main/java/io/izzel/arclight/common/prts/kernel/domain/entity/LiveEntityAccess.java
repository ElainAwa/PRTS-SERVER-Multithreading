/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity;

import io.izzel.arclight.common.prts.fixes.pipeline.PrtsChunkMapAccessor;
import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.OwnerToken;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;
import io.izzel.arclight.common.prts.kernel.diff.StateHasher;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.craftbukkit.v.CraftWorld;

import java.util.Set;

/** The one place the write-back reaches a live entity; everything here runs on the thread that owns the tick. */
public final class LiveEntityAccess {

    /** The group names of one row shape; the set is shared because the names depend only on the
     * row's class hierarchy, and one plan point reads thousands of rows with the same shape. */
    private static final Set<String> LIFECYCLE_GROUPS = Set.of("LIFECYCLE");
    private static final Set<String> LIVING_GROUPS = Set.of("LIFECYCLE", "HEALTH", "AIR");
    private static final Set<String> MOB_GROUPS = Set.of("LIFECYCLE", "HEALTH", "AIR", "MOB",
        "BRAIN", "GOAL", "NAVIGATION");

    private LiveEntityAccess() {
    }

    /** A process with no server yet answers null instead of throwing: a write-back that cannot find
     * its world does not land, and that is a refusal the caller counts rather than a fault that breaks the tick. */
    public static ServerLevel level(String worldId) {
        if (worldId == null) {
            return null;
        }
        try {
            for (World world : Bukkit.getWorlds()) {
                if (worldId.equals(world.getKey().toString())) {
                    return ((CraftWorld) world).getHandle();
                }
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
    }

    /** Finds one entity of a level by its identity. */
    public static Entity entity(ServerLevel level, int entityId) {
        return level == null ? null : level.getEntity(entityId);
    }

    /** Writes the whitelisted kinematics of one entity: position through the entity itself, not a
     * teleport, which is a different act with its own event and passenger handling. */
    public static void write(Entity entity, double x, double y, double z, double yaw, double pitch,
                             double velX, double velY, double velZ) {
        entity.setPos(x, y, z);
        entity.setYRot((float) yaw);
        entity.setXRot((float) pitch);
        entity.setDeltaMovement(velX, velY, velZ);
        // The host tick owns the tracker send pass; the write-back must not send a second time.
    }

    /**
     * Admits one native position write before the setter writes it. The caller passes the actor
     * credential its body lease already holds; this call borrows it and asks the move authority for
     * the source and target section memberships and any needed directory key. Even an unchanged
     * position validates its credential because the native method can still request the target chunk.
     * A refused action is never invoked.
     */
    public static boolean admitNativeSetPos(Entity entity, double x, double y, double z,
                                            Runnable write, OwnerRegistry registry,
                                            WriteVersionSlots versions, OwnerToken actor) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        long targetSection = SectionPos.asLong(BlockPos.containing(x, y, z));
        long sourceSection = SectionPos.asLong(BlockPos.containing(entity.getX(), entity.getY(),
            entity.getZ()));
        boolean sameSection = sourceSection == targetSection;
        // getChunkNow returns null on workers even when the chunk is already FULL; check the
        // visible ChunkMap holder so cross-section moves on worker threads see loaded chunks
        // without triggering chunk loading or blocking on a chunk task.
        if (!sameSection && !hasFullChunk(level, SectionPos.x(targetSection),
            SectionPos.z(targetSection))) {
            if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects.active()) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                    .runOnHost(() -> {
                        write.run();
                        return null;
                    });
                return true;
            }
            return false;
        }
        String worldId = level.dimension().location().toString();
        java.util.UUID uuid = entity.getUUID();
        long uuidHigh = uuid.getMostSignificantBits();
        long uuidLow = uuid.getLeastSignificantBits();
        EntityObjectGenerations.Entry genEntry = EntityObjectGenerations.shared()
            .entryForEntity(worldId, entity.getId(), uuid);
        long generation = genEntry == null ? 0L : genEntry.generation();
        String expectedDomain = genEntry != null ? genEntry.entityStateKey()
            : EntityMoveResources.ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":0";
        if (!actor.worldId().equals(worldId) || !actor.domainId().equals(expectedDomain)) {
            return false;
        }
        EntityRowIdentity identity = new EntityRowIdentity(worldId, actor.worldEpoch(), uuidHigh,
            uuidLow, entity.getId(), entity.tickCount);
        int maxAttempts = sameSection ? 1 : 128;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            boolean targetExists = sameSection
                || EntityMoveGate.LIVE_FACTS.exists(level, targetSection);
            boolean sourceEmptiesAfter = !sameSection
                && EntityMoveGate.LIVE_FACTS.emptiesAfter(level, sourceSection);
            EntityMoveResources.Move move = new EntityMoveResources.Move(identity, generation,
                sourceSection, targetSection, targetExists, sourceEmptiesAfter);
            if (NativePositionAdmission.admit(registry, versions, actor, move,
                level.getServer().getTickCount(), actor.expireTick(),
                () -> (move.sameSection()
                        || hasFullChunk(level, SectionPos.x(targetSection),
                            SectionPos.z(targetSection)))
                    && (move.sameSection() || ((!move.targetSectionExists()
                        || EntityMoveGate.LIVE_FACTS.exists(level, targetSection))
                        && (move.sourceEmptiesAfter()
                            || !EntityMoveGate.LIVE_FACTS.emptiesAfter(level, sourceSection)))),
                write)) {
                return true;
            }
            if (sameSection) {
                return false;
            }
            // Retry only while our actor credential is still validly installed; transient section
            // or world-directory contention clears in microseconds once the rival move finishes.
            var installed = registry.lookup(actor.worldId(), actor.level(), actor.domainId());
            if (installed.isEmpty() || !installed.get().equals(actor)) {
                return false;
            }
            if (attempt < 16) {
                Thread.onSpinWait();
            } else {
                java.util.concurrent.locks.LockSupport.parkNanos(20_000L);
            }
        }
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects.active()) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects
                .runOnHost(() -> {
                    write.run();
                    return null;
                });
            return true;
        }
        return false;
    }

    private static boolean hasFullChunk(ServerLevel level, int chunkX, int chunkZ) {
        Object chunkMap = level.getChunkSource().chunkMap;
        if (chunkMap instanceof PrtsChunkMapAccessor accessor) {
            var holder = accessor.prts$visibleChunk(ChunkPos.asLong(chunkX, chunkZ));
            return holder != null && holder.getChunkIfPresent(ChunkStatus.FULL) != null;
        }
        return level.getChunkSource().getChunkNow(chunkX, chunkZ) != null;
    }

    /** Reads the whitelisted kinematics of one entity into a row; the identity fields of the row are
     * carried over unchanged, so the reader answers what the entity holds, not who it is. */
    public static StateHasher.Slice read(Entity entity, StateHasher.Slice row) {
        return new StateHasher.Slice(row.worldId(), row.regionId(), row.batchId(), row.entitySeq(),
            posX(entity), posY(entity), posZ(entity), yaw(entity), pitch(entity), velX(entity),
            velY(entity), velZ(entity), row.flags(), row.slotGeneration(), row.segmentRef());
    }

    /** Reads the extended scalar matrix once on the tick thread; no live object leaves this call. */
    public static EntityRowFields readFields(Entity entity) {
        boolean removed = entity.isRemoved();
        boolean passenger = entity.isPassenger();
        int tickCount = entity.tickCount;
        Set<String> groups = LIFECYCLE_GROUPS;
        double health = -1.0;
        double maxHealth = -1.0;
        int air = -1;
        int maxAir = -1;
        if (entity instanceof LivingEntity living) {
            health = living.getHealth();
            maxHealth = living.getMaxHealth();
            air = living.getAirSupply();
            maxAir = living.getMaxAirSupply();
            groups = LIVING_GROUPS;
        }
        boolean hasTarget = false;
        boolean noAi = false;
        int brainMask = -1;
        int goalMask = -1;
        int priorityMask = -1;
        boolean navPath = false;
        boolean navProgress = false;
        double navValue = -1.0;
        if (entity instanceof Mob mob) {
            hasTarget = mob.getTarget() != null;
            noAi = mob.isNoAi();
            brainMask = 0;
            brainMask |= mob.getBrain().isActive(Activity.CORE) ? 1 : 0;
            brainMask |= mob.getBrain().isActive(Activity.IDLE) ? 2 : 0;
            brainMask |= mob.getBrain().isActive(Activity.WORK) ? 4 : 0;
            brainMask |= mob.getBrain().isActive(Activity.PLAY) ? 8 : 0;
            brainMask |= mob.getBrain().isActive(Activity.REST) ? 16 : 0;
            brainMask |= mob.getBrain().isActive(Activity.FIGHT) ? 32 : 0;
            brainMask |= mob.getBrain().isActive(Activity.PANIC) ? 64 : 0;
            goalMask = 0;
            priorityMask = 0;
            int running = 0;
            for (net.minecraft.world.entity.ai.goal.WrappedGoal goal : mob.goalSelector
                .getAvailableGoals()) {
                int priority = goal.getPriority();
                priorityMask |= 1 << Math.min(30, priority);
                if (goal.isRunning()) {
                    running++;
                    goalMask |= 1 << Math.min(30, running);
                }
            }
            navPath = mob.getNavigation().getPath() != null;
            navProgress = mob.getNavigation().isInProgress();
            navValue = navPath ? 1.0 : 0.0;
            groups = MOB_GROUPS;
        }
        return new EntityRowFields(removed, passenger, tickCount, health, maxHealth, air, maxAir,
            hasTarget, noAi, brainMask, goalMask, priorityMask, -1, -1, navPath, navProgress,
            navValue, groups);
    }

    /** This is the predicate of the takeover boundary: only a row the host itself already holds,
     * bit for bit, may be taken over without changing host semantics. */
    public static boolean identical(Entity entity, StateHasher.Slice row) {
        return KinematicIdentity.matches(row, read(entity, row));
    }

    public static double posX(Entity entity) {
        return entity.getX();
    }

    public static double posY(Entity entity) {
        return entity.getY();
    }

    public static double posZ(Entity entity) {
        return entity.getZ();
    }

    public static double yaw(Entity entity) {
        return entity.getYRot();
    }

    public static double pitch(Entity entity) {
        return entity.getXRot();
    }

    public static double velX(Entity entity) {
        return entity.getDeltaMovement().x;
    }

    public static double velY(Entity entity) {
        return entity.getDeltaMovement().y;
    }

    public static double velZ(Entity entity) {
        return entity.getDeltaMovement().z;
    }

    /** The internal dormant property of the production move gate; it is not a configuration key and
     * every shipped build leaves it off, so the write-back passes a null gate by default. */
    public static final String MOVE_GATE_PROPERTY = "arclight.prts.moveGate";

    private static volatile OwnerContext ownerContext;

    /**
     * The move admission the production write-back passes, or null while the dormant property is
     * off. When it is on, one row asks the move authority for its state, section membership and
     * directory rights before the setter runs; the facts are read here on the tick thread, so no
     * worker asks a world for an entity.
     */
    public static BatchWriteBack.MoveGate writeBackMoveGate() {
        if (!Boolean.getBoolean(MOVE_GATE_PROPERTY)) {
            return null;
        }
        OwnerContext context = ownerContext;
        if (context == null) {
            return null;
        }
        context.versions().refresh(true);
        return new EntityMoveGate(context, EntityMoveGate.LIVE_FACTS,
            (worldId, entityId) -> {
                Entity entity = entity(level(worldId), entityId);
                return entity == null ? null : new EntityMoveGate.Position(entity.getX(),
                    entity.getY(), entity.getZ());
            })::admit;
    }

    /** Binds the process owner context the dormant move gate reads; no injection means no gate. */
    public static void bindOwnerContext(OwnerContext context) {
        ownerContext = context;
    }

    /** The write-back face of this access: the gate reads the live identity and revision, the row
     * write is the one this class already performs. */
    public static BatchWriteBack.LiveAccess writeBack() {
        return new BatchWriteBack.LiveAccess() {

            @Override
            public EntityWriteBackGate.LiveRow read(String worldId, int entityId) {
                ServerLevel level = level(worldId);
                Entity entity = entity(level, entityId);
                if (entity == null) {
                    return null;
                }
                long uuidHigh = entity.getUUID().getMostSignificantBits();
                long uuidLow = entity.getUUID().getLeastSignificantBits();
                return new EntityWriteBackGate.LiveRow(uuidHigh, uuidLow,
                    EntityObjectGenerations.shared().generationOf(worldId, uuidHigh, uuidLow),
                    entity.tickCount);
            }

            @Override
            public void write(String worldId, int entityId, double x, double y, double z, double yaw,
                              double pitch, double velX, double velY, double velZ) {
                Entity entity = entity(level(worldId), entityId);
                if (entity != null) {
                    LiveEntityAccess.write(entity, x, y, z, yaw, pitch, velX, velY, velZ);
                }
            }

            @Override
            public boolean identical(String worldId, int entityId, StateHasher.Slice row) {
                Entity entity = entity(level(worldId), entityId);
                return entity != null && LiveEntityAccess.identical(entity, row);
            }
        };
    }

    /** The bit-exact kinematic comparison the takeover boundary rests on. */
    public static final class KinematicIdentity {

        private KinematicIdentity() {
        }

        public static boolean matches(StateHasher.Slice expected, StateHasher.Slice actual) {
            return sameDouble(expected.x(), actual.x())
                && sameDouble(expected.y(), actual.y())
                && sameDouble(expected.z(), actual.z())
                && sameFloat((float) expected.yaw(), (float) actual.yaw())
                && sameFloat((float) expected.pitch(), (float) actual.pitch())
                && sameDouble(expected.velX(), actual.velX())
                && sameDouble(expected.velY(), actual.velY())
                && sameDouble(expected.velZ(), actual.velZ());
        }

        public static boolean sameDouble(double left, double right) {
            return Double.doubleToRawLongBits(left) == Double.doubleToRawLongBits(right);
        }

        public static boolean sameFloat(float left, float right) {
            return Float.floatToRawIntBits(left) == Float.floatToRawIntBits(right);
        }
    }
}
