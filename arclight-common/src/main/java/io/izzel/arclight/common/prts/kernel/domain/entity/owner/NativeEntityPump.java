/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityRowIdentity;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.MoveCollisionResult;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeMoveCompute;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeMoveRead;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeMoveStage;
import io.izzel.arclight.common.prts.fixes.nativepath.PrtsBrainSensorsAccessor;
import io.izzel.arclight.common.prts.fixes.nativepath.PrtsSensorTickAccessor;
import net.minecraft.world.entity.ai.sensing.SensorType;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathNode;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathTerrain;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadWave;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeRowProgram;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeWritePump;
import io.izzel.arclight.common.prts.kernel.domain.entity.program.LiveRowSnapshot;
import io.izzel.arclight.common.prts.kernel.domain.entity.program.ReadPermit;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.AltPhaseSubComputation;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.AltPhaseStage;
import io.izzel.arclight.common.prts.fixes.ownership.PrtsLivingEntityTickStateMixin;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** The first native slice on one batch of deferred walk rows: the host freezes one path search per
 * row, the wave searches them, and the seat pump applies every row on the server thread in seat
 * order with the staged search bound. The shadow mode also plans the ordinary start search of the
 * move-to-target behavior and recomputes each hit inline; it publishes no staged result. Rows without
 * a frozen search, and rows whose read slot was refused, pump as their whole-body C form on the same
 * seat; the counters only feed the evidence line of this diagnostic mode. */
final class NativeEntityPump {

    private static final Set<ReadPermit.FieldGroup> READ_GROUPS = Set.of(
        ReadPermit.FieldGroup.IDENTITY, ReadPermit.FieldGroup.POSITION,
        ReadPermit.FieldGroup.ROTATION, ReadPermit.FieldGroup.MOTION,
        ReadPermit.FieldGroup.NAVIGATION);
    private static final long WAVE_DEADLINE_NANOS = TimeUnit.SECONDS.toNanos(5L);
    /** Wave identity: only the server thread runs a batch, so the counter has one writer. */
    private static final AtomicLong WAVE_IDS = new AtomicLong();
    private static final NativeEntityEvidence TOTALS = new NativeEntityEvidence();

    private NativeEntityPump() {
    }

    /** Only a refusal that never reached an action may fall back to the original body. */
    static boolean degradable(NativeReadWave.Witness witness) {
        if (witness.foreignWrites() > 0) {
            return false;
        }
        for (String refusal : witness.refusals().values()) {
            if (!"NOT_RUN".equals(refusal) && !"DISPATCH_REFUSED".equals(refusal)) {
                return false;
            }
        }
        return true;
    }

    private static String refusalDetail(NativeReadWave.Witness witness,
                                        List<ServerThreadOwnerPhase.DeferredRow> rows,
                                        Map<ServerThreadOwnerPhase.DeferredRow,
                                            OwnerControlledWrite.Admission> admissions) {
        StringBuilder text = new StringBuilder("foreignWrites=").append(witness.foreignWrites());
        for (Map.Entry<String, String> entry : witness.refusals().entrySet()) {
            text.append(' ').append(entry.getKey()).append('=').append(entry.getValue());
            for (ServerThreadOwnerPhase.DeferredRow row : rows) {
                OwnerControlledWrite.Admission admission = admissions.get(row);
                if (admission != null && entry.getKey().equals(rowKey(row, admission))) {
                    text.append(" seat=").append(admission.entry().seat().planSequence())
                        .append(':').append(admission.entry().seat().position())
                        .append(" node=").append(admission.entry().nodeKey());
                }
            }
        }
        return text.toString();
    }

    /** Keeps an inline read failure as an old-debt component: its object keys block the same
     * actor on later ticks until the component lawfully settles. */
    private static void retainFault(NativeReadWave<Path> wave,
                                    List<ServerThreadOwnerPhase.DeferredRow> rows,
                                    Map<ServerThreadOwnerPhase.DeferredRow,
                                        OwnerControlledWrite.Admission> admissions,
                                    io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry,
                                    Throwable cause) {
        if (rows.isEmpty()) {
            return;
        }
        OwnerControlledWrite.Admission first = admissions.get(rows.get(0));
        if (first == null) {
            return;
        }
        Component fault = new Component(wave, first.entry().seat().worldId(),
            first.entry().worldEpoch(), first.entry().seat().planSequence(), 0L,
            rows.get(0).phase().tick, registry, 0L);
        fault.failure = cause;
        String missing = null;
        for (ServerThreadOwnerPhase.DeferredRow row : rows) {
            OwnerControlledWrite.Admission admission = admissions.get(row);
            fault.admissionByRow.put(row, admission);
            fault.unadmittedObligations.add(row);
            ServerThreadOwnerPhase.RowIdentity identity =
                admission == null ? null : admission.identity();
            if (identity == null) {
                // Keep the pending record first; a fault without its approved identity must not
                // vanish, and no identity is ever rebuilt from the live object here.
                missing = admission == null ? "<no admission>" : admission.entry().nodeKey();
                continue;
            }
            fault.order.add(NativeComponentIdentity.entityKey(identity.worldId(),
                identity.worldEpoch(), identity.uuidHigh(), identity.uuidLow(),
                identity.generation(), identity.updateTick()));
        }
                retainFaulted(fault);
        if (missing != null) {
            throw new IllegalStateException(
                "a retained fault has no frozen identity for row " + missing, cause);
        }
    }


    private static Throwable firstFailure(NativeReadWave<Path> wave,
                                           NativeReadWave.Witness witness) {
        for (String key : witness.refusals().keySet()) {
            NativeRowProgram<Path> program = wave.program(key);
            if (program != null && program.failure() != null) {
                return program.failure();
            }
        }
        return null;
    }

    /** What one native batch handed back: OK means every pumped row published, FAULTED means one
     * did not, FALLBACK means a refused read wave handed nothing and the caller runs the rows. */
    enum Outcome {
        OK,
        FAULTED,
        FALLBACK
    }

    static Outcome run(SharedRuntime runtime, List<ServerThreadOwnerPhase.DeferredRow> rows,
                       Map<ServerThreadOwnerPhase.DeferredRow, OwnerControlledWrite.Admission> admissions) {
        if (rows == null || rows.isEmpty()) {
            return Outcome.OK;
        }
        NativeEntityPhase.Mode mode = NativeEntityPhase.mode();
        boolean shadow = mode == NativeEntityPhase.Mode.SHADOW;
        long tick = rows.get(0).phase().tick;
        long frozenSequence = admissions.get(rows.get(0)).entry().seat().planSequence();
        for (var row : rows) {
            var admission = admissions.get(row);
            if (admission == null || row.phase().tick != tick
                || admission.entry().seat().planSequence() != frozenSequence) {
                throw new IllegalStateException("a native batch must retain one logical plan");
            }
        }
        long readStarted = System.nanoTime();
        NativeReadWave<Path> wave = NativeReadWave.open(mode, WAVE_IDS.incrementAndGet(), tick,
            READ_GROUPS, mode == NativeEntityPhase.Mode.PARALLEL ? dispatch(runtime) : null,
            WAVE_DEADLINE_NANOS);
        var registry = io.izzel.arclight.common.prts.kernel.KernelModule.instance().owners();
        List<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain> readDomains =
            new ArrayList<>();
        for (var row : rows) {
            String worldId = row.level().dimension().location().toString();
            var known = row.phase().identities.get(row.entity().getId());
            if (known == null) {
                throw new IllegalStateException("a native reader has no frozen object identity");
            }
            readDomains.add(new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain(
                worldId, io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                "entity-state:" + known.uuidHigh() + ":" + known.uuidLow() + ":" + known.generation()));
        }
        long worldEpoch = admissions.get(rows.get(0)).entry().worldEpoch();
        var readLease = registry.acquireRead(readDomains, worldEpoch);
        if (readLease == null) {
            // A safely refusable read keeps the component's debt and stops its writes; the rest
            // of the instance keeps running instead of ending the tick.
            retainFault(wave, rows, admissions, registry,
                new IllegalStateException("native input resources are not available for stable reading"));
            return Outcome.FAULTED;
        }
        wave.retainReadLease(readLease);
        Map<ServerThreadOwnerPhase.DeferredRow, NativePathNode.Plan> plans =
            new IdentityHashMap<>();
        Map<ServerThreadOwnerPhase.DeferredRow, NativePathTerrain.Coverage> terrains =
            new IdentityHashMap<>();
        Set<ServerThreadOwnerPhase.DeferredRow> ordinaryRows =
            Collections.newSetFromMap(new IdentityHashMap<>());
        int planned = 0;
        int plannedOrdinary = 0;
        try {
            for (ServerThreadOwnerPhase.DeferredRow row : rows) {
                NativePathNode.Plan attempt;
                try {
                    attempt = NativePathNode.plan(row.level(), row.mob());
                } catch (RuntimeException absent) {
                    // A row whose plan cannot be frozen keeps its whole body and counts as plan-refused.
                    attempt = null;
                }
                boolean ordinary = false;
                if (attempt == null && mode != NativeEntityPhase.Mode.OFF) {
                    // A normal start prediction is a real read demand: delayed recomputation alone is
                    // almost never flagged in a live world, which left the wave with planned=0. In the
                    // parallel mode the staged answer is consumed by the reuse mixin, so predicting it
                    // here both drives the wave and removes the inline search; shadow still compares.
                    try {
                        attempt = NativePathNode.planStartSearch(row.level(), row.mob());
                    } catch (RuntimeException absent) {
                        attempt = null;
                    }
                    ordinary = attempt != null;
                }
                NativePathNode.Plan plan = attempt;
                OwnerControlledWrite.Admission admission = admissions.get(row);
                // A staged path search reads terrain; it may publish only while the wave holds the
                // real block-section rights of the region's actual chunks. A region with a missing
                // chunk slot is refused, not searched over fabricated air, and a refused right or a
                // coverage that moved before the acquire drops the plan to the inline whole body.
                NativePathTerrain.Coverage terrain = null;
                if (plan != null) {
                    terrain = NativePathTerrain.cover(plan.request().region(),
                        row.level().dimension().location().toString(), admission.entry().worldEpoch(),
                        registry, NativePathTerrain.levelSource(row.level()));
                    if (terrain.usable()) {
                        var terrainLease = registry.acquireRead(terrain.domains(),
                            admission.entry().worldEpoch());
                        if (terrainLease == null || !terrain.stillValid()) {
                            if (terrainLease != null) {
                                terrainLease.close();
                            }
                            terrain = null;
                        } else {
                            wave.retainReadLease(terrainLease);
                        }
                    } else {
                        terrain = null;
                    }
                    if (terrain == null) {
                        plan = null;
                        ordinary = false;
                    }
                }
                String key = rowKey(row, admission);
                // A staging key carries the wave identity: a late node of an old wave can never be bound
                // by a later tick that happens to reuse the same row/seat key.
                String stageKey = key + "|wave=" + wave.waveId();
                // Only stage a neighbour scan when the sensor will actually tick this turn: an idle
                // sensor would pay the scan with no consumer. The host freezes the set; a worker sorts it.
                List<net.minecraft.world.entity.LivingEntity> rawNeighbours = null;
                if (mode == NativeEntityPhase.Mode.PARALLEL && neighbourSensorDue(row)) {
                    net.minecraft.world.phys.AABB bounds = row.mob().getBoundingBox()
                        .inflate(16.0D, 16.0D, 16.0D);
                    rawNeighbours = row.level().getEntitiesOfClass(
                        net.minecraft.world.entity.LivingEntity.class, bounds,
                        candidate -> candidate != row.mob() && candidate.isAlive());
                }
                if (rawNeighbours != null && !rawNeighbours.isEmpty()) {
                    List<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain> neighbours =
                        new ArrayList<>();
                    String worldId = row.level().dimension().location().toString();
                    for (var neighbour : rawNeighbours) {
                        var uuid = neighbour.getUUID();
                        long generation = io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations
                            .shared().generationOf(worldId, uuid.getMostSignificantBits(), uuid.getLeastSignificantBits());
                        if (generation <= 0L) {
                            generation = io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations
                                .shared().observe(worldId, worldEpoch, uuid.getMostSignificantBits(),
                                    uuid.getLeastSignificantBits());
                        }
                        neighbours.add(new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain(
                            worldId, io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                            "entity-state:" + uuid.getMostSignificantBits() + ":" + uuid.getLeastSignificantBits()
                                + ":" + generation));
                    }
                    var neighbourLease = registry.acquireRead(neighbours, worldEpoch);
                    if (neighbourLease == null) {
                        rawNeighbours = null;
                    } else {
                        wave.retainReadLease(neighbourLease);
                    }
                }
                boolean hasNeighbours = rawNeighbours != null && !rawNeighbours.isEmpty();
                if (plan == null && !hasNeighbours) {
                    continue;
                }
                final NativePathNode.Plan frozenPlan = plan;
                final NativePathTerrain.Coverage frozenTerrain = terrain;
                final List<net.minecraft.world.entity.LivingEntity> frozenNeighbours = rawNeighbours;
                plans.put(row, plan);
                if (terrain != null) {
                    terrains.put(row, terrain);
                }
                if (ordinary) {
                    ordinaryRows.add(row);
                    plannedOrdinary++;
                }
                planned++;
                wave.issue(key, admission.entry().seat().position(),
                    identity(row), generation(row), snapshot(row, identity(row), generation(row)),
                    () -> {
                        Path path = frozenPlan == null ? null : NativePathNode.search(frozenPlan, frozenTerrain);
                        if (frozenNeighbours != null) {
                            java.util.List<net.minecraft.world.entity.LivingEntity> sorted =
                                NativeNeighborStage.order(frozenNeighbours, row.mob());
                            NativeNeighborStage.stage(stageKey, sorted);
                            // The villager's look-and-interact goal only targets nearby players within
                            // four blocks; prefilter that predicate here so the seat pump runs the
                            // remaining line-of-sight test on a tiny set instead of every neighbour.
                            java.util.List<net.minecraft.world.entity.LivingEntity> players =
                                new java.util.ArrayList<>();
                            for (net.minecraft.world.entity.LivingEntity candidate : sorted) {
                                if (candidate.getType() == net.minecraft.world.entity.EntityType.PLAYER
                                    && candidate.distanceToSqr(row.mob()) <= 16.0D) {
                                    players.add(candidate);
                                }
                            }
                            NativeGoalStage.stage(stageKey, players);
                        }
                        return path;
                    });
            }
            long planNanos = System.nanoTime() - readStarted;
            if (mode == NativeEntityPhase.Mode.PARALLEL) {
                var executor = runtime.executor();
                if (executor == null) {
                    throw new IllegalStateException("the shared native executor is unavailable");
                }
                long planSequence = admissions.get(rows.get(0)).entry().seat().planSequence();
                var plan = io.izzel.arclight.common.prts.kernel.KernelModule.instance().plans()
                    .planOf(planSequence);
                if (plan == null || plan.planSequence() != planSequence) {
                    throw new IllegalStateException("the native read wave lost its frozen plan");
                }
                wave.run(executor, plan);
            } else {
                wave.run();
            }
            NativeReadWave.Witness witness = wave.sealReadPhase();
            if (witness == null) {
                // Reads are still in flight: the tick keeps its read obligation and must not run a
                // write phase under leases it cannot release.
                throw new IllegalStateException(
                    "the native read wave did not exit before its write phase");
            }
            // A refused read wave holds no right it could hand to the write wave. Its rows keep
            // their whole body and publish nothing staged; only a clean wave transfers domains.
            boolean cleanWitness = witness.clean();
            if (!cleanWitness) {
                // Release this wave's read leases before the rows are re-admitted under their own
                // permits; otherwise the same-domain reader blocks every body lease.
                wave.close();
                // Drop this wave's staged neighbour and goal results before any row falls back.
                io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage
                    .clearWave(wave.waveId());
                io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage
                    .clearWave(wave.waveId());
                if (!degradable(witness)) {
                    // A real read fault or a foreign write keeps its obligation; it never falls back
                    // to a second run of the original body.
                    String detail = refusalDetail(witness, rows, admissions);
                    Throwable cause = firstFailure(wave, witness);
                    retainFault(wave, rows, admissions, registry, cause);
                    // The component stops this round's writes here. Every row keeps its identity,
                    // seat and obligation, and the owner boundary settles the account as a fault;
                    // the instance keeps its other work instead of ending the tick.
                    System.out.println("[PRTS] native-read-fault " + detail);
                    return Outcome.FAULTED;
                }
                if (io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.present()) {
                    retainFault(wave, rows, admissions, registry, null);
                    throw new IllegalStateException(
                        "a fallback cannot run under an active write-wave borrow");
                }
                return Outcome.FALLBACK;
            }
            if (io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.present()) {
                // The inline path opens no borrow of its own, so an active scope here belongs to
                // an outer wave. Stop this batch before any ticket begins and keep every row.
                retainFault(wave, rows, admissions, registry,
                    new IllegalStateException("an outer write-wave borrow is active"));
                return Outcome.FAULTED;
            }
            long readNanos = System.nanoTime() - readStarted;
            List<NativePumpRow> pumpRows = new ArrayList<>(rows.size());
            for (ServerThreadOwnerPhase.DeferredRow row : rows) {
                OwnerControlledWrite.Admission admission = admissions.get(row);
                NativeRowProgram<Path> program = wave.program(rowKey(row, admission));
                boolean ready = cleanWitness
                    && program != null && program.state() == NativeRowProgram.State.READY;
                NativePathNode.Plan plan = ready ? plans.get(row) : null;
                boolean ordinary = plan != null && ordinaryRows.contains(row);
                String stageKey = rowKey(row, admission) + "|wave=" + wave.waveId();
                pumpRows.add(new NativePumpRow(row, admission, stageKey,
                    plan == null ? null : plan.request(), ready ? program.result() : null, ready,
                    ordinary, ready ? terrains.get(row) : null));
            }
            var frozenPlan = io.izzel.arclight.common.prts.kernel.KernelModule.instance().plans()
                .planOf(frozenSequence);
            if (frozenPlan == null) {
                throw new IllegalStateException("the write wave lost its frozen graph");
            }
            var context = io.izzel.arclight.common.prts.kernel.KernelModule.instance().ownerContext();
            List<io.izzel.arclight.common.prts.kernel.auth.OwnerToken> candidates =
                new ArrayList<>();
            java.util.Set<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain>
                candidateDomains = new java.util.HashSet<>();
            for (ServerThreadOwnerPhase.DeferredRow row : rows) {
                var admission = admissions.get(row);
                var key = new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry
                    .OwnershipDomain(admission.entry().seat().worldId(),
                        io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                        admission.entry().nodeKey());
                if (candidateDomains.add(key)) {
                    if (!declaredActor(frozenPlan.graph(), admission.entry().nodeKey(),
                        key.worldId(), key.domainId(), context.primarySite().siteId())) {
                        throw new IllegalStateException(
                            "a native actor has no matching frozen owner demand");
                    }
                    candidates.add(OwnerBodyLease.candidate(registry, context,
                        key.worldId(), key.domainId(), tick,
                        admission.entry().seat().planSequence()));
                }
            }
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention retention =
                !cleanWitness || candidates.isEmpty()
                    ? null : wave.handoffToWriteWave(registry, candidates);
            if (retention == null && !candidates.isEmpty() && cleanWitness) {
                throw new IllegalStateException(
                    "the write wave could not transfer its declared actor domains");
            }
            if (retention != null) {
                for (ServerThreadOwnerPhase.DeferredRow row : rows) {
                    OwnerControlledWrite.Admission admission = admissions.get(row);
                    ServerThreadOwnerPhase.RowIdentity identity =
                        admission == null ? null : admission.identity();
                    if (identity == null) {
                        retainFault(wave, rows, admissions, registry,
                            new IllegalStateException("a write wave row has no frozen identity"));
                        wave.close();
                        retention.finish(false);
                        return Outcome.FAULTED;
                    }
                    String domainId = io.izzel.arclight.common.prts.kernel.commit
                        .FrozenDeclarations.ENTITY_STATE_PREFIX + identity.uuidHigh() + ":"
                        + identity.uuidLow() + ":" + identity.generation();
                    if (retention.tokenFor(new io.izzel.arclight.common.prts.kernel.auth
                        .OwnerRegistry.OwnershipDomain(identity.worldId(),
                            io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT, domainId))
                        == null) {
                        // The wave's own retention does not lend this actor: refuse before begin.
                        retainFault(wave, rows, admissions, registry,
                            new IllegalStateException("the write wave does not declare " + domainId));
                        wave.close();
                        retention.finish(false);
                        return Outcome.FAULTED;
                    }
                }
            }
            io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow scope = retention == null
                ? null : io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.begin(retention);
            long comparedBefore = shadow ? NativePathStage.comparedOrdinary() : 0L;
            long mismatchedBefore = shadow ? NativePathStage.mismatchedOrdinary() : 0L;
            NativeWritePump.Result result;
            boolean faulted = false;
            Throwable primary = null;
            try {
                result = NativeWritePump.run(pumpRows,
                    () -> retention != null && retention.faultMarked());
                faulted = result.faulted();
            } catch (RuntimeException | Error failure) {
                faulted = true;
                primary = failure;
                throw failure;
            } finally {
                Throwable settlement = null;
                try {
                    if (scope != null) {
                        io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.end(scope);
                    }
                } catch (RuntimeException | Error failure) {
                    settlement = failure;
                }
                try {
                    if (retention != null) {
                        retention.finish(faulted || retention.faultMarked() || settlement != null);
                    }
                } catch (RuntimeException | Error failure) {
                    if (settlement == null) {
                        settlement = failure;
                    } else {
                        settlement.addSuppressed(failure);
                    }
                }
                for (NativePumpRow pumpRow : pumpRows) {
                    try {
                        NativeNeighborStage.discard(pumpRow.stageKey());
                        NativeGoalStage.discard(pumpRow.stageKey());
                    } catch (RuntimeException | Error failure) {
                        if (settlement == null) {
                            settlement = failure;
                        } else {
                            settlement.addSuppressed(failure);
                        }
                    }
                }
                if (settlement != null) {
                    if (primary != null) {
                        primary.addSuppressed(settlement);
                    } else if (settlement instanceof RuntimeException runtimeFailure) {
                        throw runtimeFailure;
                    } else if (settlement instanceof Error errorFailure) {
                        throw errorFailure;
                    }
                }
            }
            int comparedOrdinary = shadow
                ? (int) (NativePathStage.comparedOrdinary() - comparedBefore) : 0;
            int mismatchOrdinary = shadow
                ? (int) (NativePathStage.mismatchedOrdinary() - mismatchedBefore) : 0;
            int unusedOrdinary = unusedOrdinary(plannedOrdinary, comparedOrdinary);
            record(TOTALS, witness, result, rows.size(), planned, plannedOrdinary, comparedOrdinary,
                mismatchOrdinary, unusedOrdinary, readNanos, planNanos, tick);
            System.out.println("[PRTS] native-neighbor staged="
                + io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage.staged()
                + " consumed="
                + io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage.consumed());
            System.out.println("[PRTS] native-goal staged="
                + io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage.staged()
                + " consumed="
                + io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage.consumed());
            return result.faulted() ? Outcome.FAULTED : Outcome.OK;
        } finally {
            wave.close();
        }
    }

    /** A per-level component whose read programs were issued at the pre-tick freeze and whose owner
     * barrier/consumes run only when the server thread services the owner queue at the tail. */
    static final class Component {

        record Issued(String entityKey, String rowKey, String stageKey, int seat, String domainId,
                      NativePathNode.Plan plan, NativePathTerrain.Coverage terrain, boolean ordinary) {
        }

        /** Bound at the tail, when the reads really start; null while only prepared metadata exists. */
        volatile NativeReadWave<Path> wave;
        final String worldId;
        final long worldEpoch;
        final long planSequence;
        final long worldSetGeneration;
        final long tick;
        final io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry;
        final long deadlineNanos;
        final java.util.LinkedHashMap<String, Issued> issued = new java.util.LinkedHashMap<>();
        /** Every declared actor key, in ascending seat order (the consume chain covers all of them,
         * including a whole-body row that had no staged read). */
        final java.util.List<String> order = new java.util.ArrayList<>();
        final java.util.Map<String, Integer> seatByEntity = new java.util.HashMap<>();
        final java.util.Map<String, String> domainByEntity = new java.util.HashMap<>();

        volatile java.util.List<ServerThreadOwnerPhase.DeferredRow> controlled = java.util.List.of();
        volatile java.util.Map<ServerThreadOwnerPhase.DeferredRow, OwnerControlledWrite.Admission>
            admissions = java.util.Map.of();
        volatile java.util.Map<String, NativePumpRow> pumpByEntity = java.util.Map.of();
        volatile java.util.List<NativePumpRow> pumpRows = java.util.List.of();
        volatile io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention retention;
        volatile io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor.Execution execution;
        volatile NativeReadWave.Witness witness;
        volatile boolean tailReady;
        volatile boolean settled;
        volatile boolean faulted;
        volatile boolean overdue;
        volatile Throwable failure;
        volatile int pumped;
        final java.util.List<ServerThreadOwnerPhase.DeferredRow> unadmittedObligations =
            new java.util.ArrayList<>();
        final java.util.Map<ServerThreadOwnerPhase.DeferredRow, OwnerControlledWrite.Admission>
            admissionByRow = new java.util.IdentityHashMap<>();

        void retainUnadmitted(ServerThreadOwnerPhase.DeferredRow row) {
            java.util.Objects.requireNonNull(row, "row");
            if (!unadmittedObligations.contains(row)) {
                unadmittedObligations.add(row);
            }
            faulted = true;
        }

        Component(NativeReadWave<Path> wave, String worldId, long worldEpoch, long planSequence,
                  long worldSetGeneration, long tick,
                  io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry, long deadlineNanos) {
            this.wave = wave;
            this.worldId = worldId;
            this.worldEpoch = worldEpoch;
            this.planSequence = planSequence;
            this.worldSetGeneration = worldSetGeneration;
            this.tick = tick;
            this.registry = registry;
            this.deadlineNanos = deadlineNanos;
        }

        void start(io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor) {
            java.util.List<io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                .NativeStageGraph.Stage> consumes = new java.util.ArrayList<>(order.size());
            for (String entityKey : order) {
                int seat = seatByEntity.getOrDefault(entityKey, 0);
                String domain = domainByEntity.get(entityKey);
                consumes.add(new io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                    .NativeStageGraph.Stage("entity-consume:" + wave.waveId() + ":" + entityKey,
                    seat, java.util.List.of(), writeRefs(domain), ownerDemands(domain), tick,
                    () -> consume(entityKey)));
            }
            var continuation = new NativeReadWave.Continuation<Path>() {
                @Override
                public io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                    .NativeStageGraph.Stage barrier(java.util.List<NativeRowProgram<Path>> reads) {
                    return new io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                        .NativeStageGraph.Stage("entity-barrier:" + wave.waveId(), 0,
                        java.util.List.of(), java.util.List.of(), java.util.List.of(), tick,
                        Component.this::barrier);
                }

                @Override
                public java.util.List<io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec
                    .NativeStageGraph.Stage> consumes(java.util.List<NativeRowProgram<Path>> reads) {
                    return consumes;
                }
            };
            this.barrierKey = "entity-barrier:" + wave.waveId();
            this.graphAccount = SharedRuntime.shared() == null ? null
                : SharedRuntime.shared().account();
            this.execution = wave.asyncStart(executor, worldId, worldEpoch, planSequence,
                worldSetGeneration, deadlineNanos, continuation,
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch
                    ::enqueueCompletion, this::cleanup, this::cleanupFailure);
            PENDING_COMPONENTS.add(this);
        }

        /** The whole component's logical unit is running only while the owner is doing its barrier or
         * consumes; while it waits on the pool it is honestly WAIT_RESULT, not a RUNNING unit that
         * holds no CPU. */
        void parentRunning() {
            var account = parentAccount;
            if (account != null && parentUnit != null) {
                account.markRunning(parentUnit);
            }
        }

        void parentWaiting() {
            var account = parentAccount;
            if (account != null && parentUnit != null) {
                account.markWaitResult(parentUnit);
            }
        }

        /** Resumes a barrier that suspended in WAIT_RESULT before the tail, running the real seal and
         * settling it so the executor releases the consume chain. */
        void resumeTail() {
            var cohort = execution == null ? null : execution.cohort();
            if (cohort == null || barrierKey == null || !barrierHeld
                || cohort.state(barrierKey)
                    != io.izzel.arclight.common.prts.kernel.generic.ExecutionCohort.State.WAITING) {
                return;
            }
            if (!cohort.claimResume(barrierKey)) {
                return;
            }
            io.izzel.arclight.common.prts.kernel.jobs.WorkAccount account = graphAccount;
            if (account != null) {
                account.markRunning(io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.unitId(
                    barrierKey, tick));
            }
            boolean success = true;
            Throwable failure = null;
            try {
                runBarrierWork();
            } catch (RuntimeException | Error thrown) {
                faulted = true;
                failure = thrown;
                success = false;
            }
            cohort.settleResumed(barrierKey, success, failure,
                success ? "tail-gate" : "barrier-fault");
        }

        private java.util.List<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.DomainRef>
        writeRefs(String domain) {
            return java.util.List.of(new io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration
                .DomainRef(worldId, domain, io.izzel.arclight.common.prts.kernel
                    .auth.WriteLevel.OBJECT.ordinal()));
        }

        private java.util.List<io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.OwnerDemand>
        ownerDemands(String domain) {
            String site = io.izzel.arclight.common.prts.kernel.KernelModule.instance().ownerContext()
                .primarySite().siteId();
            return java.util.List.of(new io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration
                .OwnerDemand(worldId, io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                    domain, io.izzel.arclight.common.prts.kernel.auth.HolderKind.REGISTERED,
                    site, 1));
        }

        /** The barrier suspends in WAIT_RESULT until the real tail publishes the controlled rows; the
         * executor then releases no consume on an empty component. The tail resumes this same body. */
        private void barrier() {
            if (faulted) {
                // A faulted component must not seal/hand off or write; the fault path settles it.
                throw new IllegalStateException(
                    "a faulted native component does not run its owner barrier");
            }
            if (!tailReady) {
                holdBarrier();
                return;
            }
            runBarrierWork();
        }

        private void holdBarrier() {
            io.izzel.arclight.common.prts.kernel.jobs.WorkAccount account = graphAccount;
            if (account == null || barrierKey == null) {
                throw new IllegalStateException(
                    "the tail gate has no graph unit to suspend; refusing to run an empty barrier");
            }
            if (!account.markWaitResult(
                io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.unitId(barrierKey, tick))) {
                throw new IllegalStateException("the tail gate could not suspend the barrier unit");
            }
            barrierHeld = true;
        }

        /** Seals the read phase, builds the pump rows, and transfers the declared actor domains all
         * or nothing. Runs on the owner thread once the reads are terminal. */
        private void runBarrierWork() {
            if (faulted) {
                // resumeTail calls this directly, bypassing barrier()'s gate; a fault must refuse
                // here itself so no seal/handoff (world effect) runs under a faulted component.
                throw new IllegalStateException(
                    "a faulted native component does not seal or hand off");
            }
            NativeReadWave.Witness sealed = wave.sealReadPhase();
            if (sealed == null) {
                faulted = true;
                throw new IllegalStateException(
                    "the native read wave did not exit before its barrier");
            }
            witness = sealed;
            boolean cleanWitness = sealed.clean();
            if (!cleanWitness) {
                // Same rule as the inline path: a refused wave releases its read leases before any
                // row is re-admitted under its own permit.
                wave.close();
            }
            java.util.Map<String, NativePumpRow> byEntity = new java.util.LinkedHashMap<>();
            java.util.List<NativePumpRow> built = new java.util.ArrayList<>(controlled.size());
            for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
                String entityKey = entityKey(row);
                if (entityKey == null) {
                    continue;
                }
                OwnerControlledWrite.Admission admission = admissions.get(row);
                Issued data = issued.get(entityKey);
                NativeRowProgram<Path> program = data == null ? null : wave.program(data.rowKey());
                boolean ready = cleanWitness
                    && program != null && program.state() == NativeRowProgram.State.READY;
                String stageKey = data != null ? data.stageKey()
                    : rowKey(row, admission) + "|wave=" + wave.waveId();
                NativePathNode.Plan plan = ready ? data.plan() : null;
                boolean ordinary = plan != null && data.ordinary();
                NativePumpRow pump = new NativePumpRow(row, admission, stageKey,
                    plan == null ? null : plan.request(), ready ? program.result() : null, ready,
                    ordinary, ready ? data.terrain() : null);
                byEntity.put(entityKey, pump);
                built.add(pump);
            }
            pumpByEntity = byEntity;
            pumpRows = java.util.List.copyOf(built);
            var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
            var frozenPlan = module.plans().planOf(planSequence);
            if (frozenPlan == null) {
                faulted = true;
                throw new IllegalStateException("the write wave lost its frozen graph");
            }
            var context = module.ownerContext();
            java.util.List<io.izzel.arclight.common.prts.kernel.auth.OwnerToken> candidates =
                new java.util.ArrayList<>();
            java.util.Set<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain>
                seen = new java.util.HashSet<>();
            for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
                var admission = admissions.get(row);
                var key = new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry
                    .OwnershipDomain(admission.entry().seat().worldId(),
                        io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                        admission.entry().nodeKey());
                if (!seen.add(key)) {
                    continue;
                }
                if (!declaredActor(frozenPlan.graph(), admission.entry().nodeKey(), key.worldId(),
                    key.domainId(), context.primarySite().siteId())) {
                    faulted = true;
                    throw new IllegalStateException(
                        "a native actor has no matching frozen owner demand");
                }
                candidates.add(OwnerBodyLease.candidate(registry, context, key.worldId(),
                    key.domainId(), tick, planSequence));
            }
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention handed =
                !cleanWitness || candidates.isEmpty()
                    ? null : wave.handoffToWriteWave(registry, candidates);
            if (handed == null && !candidates.isEmpty() && cleanWitness) {
                faulted = true;
                throw new IllegalStateException(
                    "the write wave could not transfer its declared actor domains");
            }
            retention = handed;
        }

        /** Writes one row inside its own borrow scope; the scope never survives the call. */
        private void consume(String entityKey) {
            if (faulted) {
                // Never write under a faulted component, even if a consume node was already queued.
                throw new IllegalStateException(
                    "a faulted native component does not write a consume");
            }
            NativePumpRow pump = pumpByEntity.get(entityKey);
            if (pump == null) {
                return;
            }
            var scope = retention == null ? null
                : io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.begin(retention);
            try {
                NativeWritePump.Result result = NativeWritePump.run(java.util.List.of(pump),
                    () -> retention != null && retention.faultMarked());
                pumped += result.pumped();
                if (result.faulted()) {
                    faulted = true;
                }
            } catch (RuntimeException | Error failure) {
                faulted = true;
                throw failure;
            } finally {
                if (scope != null) {
                    io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow.end(scope);
                }
            }
        }

        private final java.util.concurrent.atomic.AtomicBoolean retentionSettled =
            new java.util.concurrent.atomic.AtomicBoolean();
        private final java.util.concurrent.atomic.AtomicBoolean closeArmed =
            new java.util.concurrent.atomic.AtomicBoolean();
        volatile boolean retentionFailed;
        /** An unknown effect prefix was possible and must retain its right past the close. */
        volatile boolean effectRetained;
        volatile io.izzel.arclight.common.prts.kernel.jobs.WorkAccount parentAccount;
        volatile String parentUnit;
        /** The executor's own graph account, whose unit this barrier suspends in WAIT_RESULT. */
        volatile io.izzel.arclight.common.prts.kernel.jobs.WorkAccount graphAccount;
        volatile String barrierKey;
        volatile boolean barrierHeld;

        private void cleanup() {
            finalizeCleanup(null);
        }

        private void cleanupFailure(Throwable failure) {
            finalizeCleanup(failure);
        }

        /** Settles the retention once and arms the physical-exit terminal. It never marks settled and
         * never releases a lease while a read is still running: the {@link NativeReadWave#onClosed}
         * hook settles when the last read has really exited. Any failure is kept on the component and
         * closes the parent account PARTIAL, never swallowed and never faked as a clean settle. */
        private void finalizeCleanup(Throwable sinkFailure) {
            if (sinkFailure != null) {
                faulted = true;
                failure = combine(failure, sinkFailure);
            }
            if (retentionSettled.compareAndSet(false, true)) {
                if (faulted || overdue) {
                    for (ServerThreadOwnerPhase.DeferredRow row : unstarted()) {
                        retainUnadmitted(row);
                    }
                }
                // The retained right is authoritative: OwnerBodyLease.isolate marks the wave only
                // when a row really reached a possible effect, so a pre-effect fault releases clean
                // and an unknown prefix is kept past the close. The bookkeeping counter is not used
                // as an effect fact.
                boolean retainEffect = retention != null && retention.faultMarked();
                effectRetained = retainEffect;
                try {
                    if (retention != null) {
                        retention.finish(retainEffect);
                    }
                } catch (RuntimeException | Error settle) {
                    faulted = true;
                    retentionFailed = true;
                    failure = combine(failure, settle);
                }
                for (NativePumpRow pump : pumpRows) {
                    try {
                        NativeNeighborStage.discard(pump.stageKey());
                        NativeGoalStage.discard(pump.stageKey());
                    } catch (RuntimeException | Error discard) {
                        faulted = true;
                        failure = combine(failure, discard);
                    }
                }
            }
            if (settled || !closeArmed.compareAndSet(false, true)) {
                return;
            }
            // The hook runs on the thread that physically closes the wave; it only settles the
            // component's accounting and tracking, never a world/owner mutation.
            wave.onClosed(this::markSettled);
            wave.close();
        }

        private synchronized void markSettled() {
            if (settled) {
                return;
            }
            settled = true;
            io.izzel.arclight.common.prts.kernel.jobs.WorkAccount account = parentAccount;
            String unit = parentUnit;
            if (account != null && unit != null) {
                account.close(unit, faulted
                    ? io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.Outcome.PARTIAL_FAULT
                    : io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.Outcome.DONE,
                    faulted ? "component-fault" : "component-done");
            }
            PENDING_COMPONENTS.remove(this);
            if (retentionFailed || effectRetained || !unadmittedObligations.isEmpty()) {
                // An unresolved retention or an unknown effect prefix still owns isolated tokens:
                // keep the component for right tracking so the actors stay quarantined and the next
                // owner cannot host-tick them until the fault is explicitly resolved. The wave
                // being closed is not the same as the fault being resolved.
                RETAINED_FAULTS.add(this);
            }
        }

        /** Cancels every pending graph node after a partial start; the physical reads still exit on
         * their own and the close hook settles the component then. */
        void cancelCohort() {
            var cohort = execution == null ? null : execution.cohort();
            if (cohort == null) {
                return;
            }
            for (var node : cohort.graph().nodes()) {
                cohort.expire(node.key());
            }
        }

        /** Cancels the still-pending read nodes of an overdue component. This runs only on a real
         * deadline miss; the reads carry no effect, so cancelling them is fault-safe and never a
         * FULL success claim. Physical tasks still exit on their own. */
        void expireOverdue() {
            var cohort = execution == null ? null : execution.cohort();
            if (cohort == null) {
                return;
            }
            for (var node : cohort.graph().nodes()) {
                cohort.expire(node.key());
            }
        }

        /** Whether this component issued this exact object; the component is the current tick's, so
         * any issued key for the object means it manages it this tick regardless of the live tick
         * count (which the prefix effect can already have moved). */
        boolean manages(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                        long generation) {
            if (settled) {
                return false;
            }
            String prefix = NativeComponentIdentity.objectPrefix(worldId, worldEpoch, uuidHigh,
                uuidLow, generation);
            for (String key : order) {
                if (NativeComponentIdentity.matchesObject(key, prefix)) {
                    return true;
                }
            }
            return false;
        }

        /** Controlled rows whose ticket never began, so an overdue tail disposes their declared
         * seat no-effect instead of leaving the prefix log blocked into the next tick. */
        java.util.List<ServerThreadOwnerPhase.DeferredRow> unstarted() {
            java.util.List<ServerThreadOwnerPhase.DeferredRow> rows = new java.util.ArrayList<>();
            for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
                String key = entityKey(row);
                NativePumpRow pump = key == null ? null : pumpByEntity.get(key);
                if (pump == null || !pump.ticketBegan()) {
                    rows.add(row);
                }
            }
            return rows;
        }

        private String entityKey(ServerThreadOwnerPhase.DeferredRow row) {
            ServerThreadOwnerPhase.RowIdentity identity = row.phase().identities.get(row.entity().getId());
            if (identity == null) {
                return null;
            }
            return NativeComponentIdentity.entityKey(identity.worldId(), identity.worldEpoch(),
                identity.uuidHigh(), identity.uuidLow(), identity.generation(),
                identity.updateTick());
        }

        private static Throwable combine(Throwable base, Throwable extra) {
            if (base == null) {
                return extra;
            }
            if (base != extra) {
                base.addSuppressed(extra);
            }
            return base;
        }
    }

    /** Components whose graph is still live, so a later tail can service their owner completions
     * even when that tick has no deferred rows of its own. The single server thread is the writer. */
    private static final java.util.List<Component> PENDING_COMPONENTS =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Components whose retention could not settle: their isolated tokens still own their actors, so
     * the reference is kept for right tracking and the actors stay host-skipped. */
    private static final java.util.List<Component> RETAINED_FAULTS =
        new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Keeps a fault-retained component (and its original-identity debt) in the host-skip set even
     * though it never entered the pending list because it could not start its reads. */
    static void retainFaulted(Component component) {
        if (component == null) {
            return;
        }
        component.faulted = true;
        for (Component existing : RETAINED_FAULTS) {
            if (existing == component) {
                return;
            }
        }
        RETAINED_FAULTS.add(component);
    }

    /**
     * Prepares the declared group's component metadata at the pre-tick freeze without taking any
     * actor read or starting any worker. The actual reads start at the tail, after every Pre callback
     * of this level tick has run, so the read phase is stable against NeoForge Pre listeners; a
     * mutation before the read can no longer race it. The metadata is enough for the call site to
     * classify (managed / old-debt) actors and host-skip them.
     */
    static Component prepareComponent(ServerThreadOwnerPhase.LevelPhase phase,
                                      java.util.List<Mob> declared, long deadlineNanos) {
        if (phase == null || declared == null || declared.isEmpty()
            || NativeEntityPhase.mode() != NativeEntityPhase.Mode.PARALLEL) {
            return null;
        }
        String worldId = phase.level.dimension().location().toString();
        var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        var plan = module.plans().latest();
        if (plan == null || plan.tickIndex() != phase.tick) {
            return null;
        }
        long worldEpoch = module.guard().worldEpochs().epochOf(worldId);
        if (worldEpoch <= 0L) {
            return null;
        }
        Component component = new Component(null, worldId, worldEpoch, plan.planSequence(),
            plan.worldSetGeneration(), phase.tick, module.owners(), deadlineNanos);
        var admission = module.ownerSyncListeners().admission();
        for (Mob mob : declared) {
            ServerThreadOwnerPhase.RowIdentity identity = phase.identities.get(mob.getId());
            if (identity == null || !worldId.equals(identity.worldId())) {
                continue;
            }
            // An actor still owned by an older unsettled component keeps its right and is skipped.
            if (owns(identity.worldId(), identity.worldEpoch(), identity.uuidHigh(),
                identity.uuidLow(), identity.generation())) {
                continue;
            }
            if (!io.izzel.arclight.common.prts.kernel.decision.EventChainAdmission
                .rowAdmissible(admission)) {
                continue;
            }
            String domain = "entity-state:" + identity.uuidHigh() + ":" + identity.uuidLow() + ":"
                + identity.generation();
            int seat = seatOf(plan, worldId, domain);
            if (seat < 0) {
                continue;
            }
            String entityKey = NativeComponentIdentity.entityKey(worldId, worldEpoch,
                identity.uuidHigh(), identity.uuidLow(), identity.generation(),
                identity.updateTick());
            component.order.add(entityKey);
            component.seatByEntity.put(entityKey, seat);
            component.domainByEntity.put(entityKey, domain);
        }
        if (component.order.isEmpty()) {
            return null;
        }
        component.order.sort(java.util.Comparator.comparingInt(component.seatByEntity::get));
        return component;
    }

    /**
     * Starts the real reads at the tail, after every Pre callback of the tick has run. It takes each
     * controlled actor's read right, issues its read against the now-stable state, and starts the
     * async stage graph. It never waits; a component whose reads only finish later is settled by the
     * next tail/service and retains its debt. Returns false when it could not start; the caller still
     * drains and settles it.
     */
    static StartStatus beginReads(Component component, SharedRuntime runtime,
                              io.izzel.arclight.common.prts.kernel.plan.TickPlan plan,
                              java.util.List<ServerThreadOwnerPhase.DeferredRow> controlled,
                              java.util.Map<ServerThreadOwnerPhase.DeferredRow,
                                  OwnerControlledWrite.Admission> admissions) {
        if (component == null) {
            return StartStatus.NOT_STARTED;
        }
        if (component.wave != null) {
            return StartStatus.STARTED;
        }
        component.controlled = java.util.List.copyOf(controlled);
        component.admissions = admissions;
        // Publish every controlled actor's obligation identity before any worker exists, so a start
        // failure below can still retain the whole due debt and host-skip the original identity.
        for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
            String entityKey = component.entityKey(row);
            if (entityKey == null) {
                continue;
            }
            OwnerControlledWrite.Admission admission = admissions.get(row);
            String domain = component.domainByEntity.get(entityKey);
            int seat = component.seatByEntity.getOrDefault(entityKey, -1);
            if (domain == null && admission != null) {
                domain = admission.entry().nodeKey();
                component.domainByEntity.put(entityKey, domain);
            }
            if (seat < 0 && admission != null) {
                seat = admission.entry().seat().position();
                component.seatByEntity.put(entityKey, seat);
            }
            if (!component.order.contains(entityKey)) {
                component.order.add(entityKey);
            }
        }
        component.order.sort(java.util.Comparator.comparingInt(
            key -> component.seatByEntity.getOrDefault(key, Integer.MAX_VALUE)));
        var executor = runtime == null ? null : runtime.executor();
        var account = runtime == null ? null : runtime.account();
        if (executor == null || account == null || plan == null) {
            component.faulted = true;
            return StartStatus.NOT_STARTED;
        }
        NativeReadWave<Path> opened = NativeReadWave.open(NativeEntityPhase.Mode.PARALLEL,
            WAVE_IDS.incrementAndGet(), component.tick, READ_GROUPS, dispatch(runtime),
            Math.max(1L, component.deadlineNanos - System.nanoTime()));
        component.wave = opened;
        try {
            for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
                String entityKey = component.entityKey(row);
                if (entityKey == null) {
                    continue;
                }
                String domain = component.domainByEntity.get(entityKey);
                if (domain == null) {
                    continue;
                }
                var lease = component.registry.acquireRead(java.util.List.of(
                    new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain(
                        component.worldId, io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT,
                        domain)), component.worldEpoch);
                if (lease == null) {
                    failStart(component, opened);
                    return StartStatus.NOT_STARTED;
                }
                opened.retainReadLease(lease);
                Component.Issued data = issueRead(component, row.phase(), plan, row.mob(),
                    component.worldId, component.worldEpoch, component.registry);
                if (data != null) {
                    component.issued.put(entityKey, data);
                }
            }
            String parentKey = "entity-component:" + opened.waveId();
            String parentUnit = io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.unitId(parentKey,
                component.tick);
            if (!account.offer(new io.izzel.arclight.common.prts.kernel.jobs.WorkAccount.Unit(
                parentUnit, parentKey, component.worldId, "entity"))) {
                failStart(component, opened);
                return StartStatus.NOT_STARTED;
            }
            account.markReady(parentUnit);
            account.markRunning(parentUnit);
            component.parentAccount = account;
            component.parentUnit = parentUnit;
            try {
                component.start(executor);
            } catch (RuntimeException | Error failure) {
                // The executor may already have submitted read/owner nodes before throwing. Fault the
                // component, refuse its owner effects, retain the owed rows, register it so its
                // physical reads are tracked, and fault-settle the account when they exit.
                component.failure = Component.combine(component.failure, failure);
                for (ServerThreadOwnerPhase.DeferredRow row : controlled) {
                    component.retainUnadmitted(row);
                }
                PENDING_COMPONENTS.add(component);
                component.cancelCohort();
                component.finalizeCleanup(failure);
                return StartStatus.PARTIAL_START_FAILURE;
            }
            component.parentWaiting();
            return StartStatus.STARTED;
        } catch (RuntimeException | Error failure) {
            component.failure = Component.combine(component.failure, failure);
            failStart(component, opened);
            return StartStatus.NOT_STARTED;
        }
    }

    /** A failed pre-start: fault the component, release the unstarted wave and clear its ref so it is
     * never mistaken for a started one. The published obligation keys stay for debt retention. */
    private static void failStart(Component component, NativeReadWave<Path> opened) {
        component.faulted = true;
        try {
            opened.close();
        } finally {
            if (component.wave == opened) {
                component.wave = null;
            }
        }
    }

    /** Issues one actor's read; null means the row had nothing safe to read and stays whole-body. */
    private static Component.Issued issueRead(Component component,
            ServerThreadOwnerPhase.LevelPhase phase,
            io.izzel.arclight.common.prts.kernel.plan.TickPlan plan, Mob mob, String worldId,
            long worldEpoch,
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry) {
        ServerThreadOwnerPhase.RowIdentity identity = phase.identities.get(mob.getId());
        if (identity == null || !worldId.equals(identity.worldId())) {
            return null;
        }
        long uuidHigh = identity.uuidHigh();
        long uuidLow = identity.uuidLow();
        long generation = identity.generation();
        String domain = "entity-state:" + uuidHigh + ":" + uuidLow + ":" + generation;
        int seat = seatOf(plan, worldId, domain);
        if (seat < 0) {
            return null;
        }
        String rowKey = worldId + "|" + domain + "|" + seat;
        // The key carries the exact incarnation, object generation and logical tick, so a component
        // from an older tick can never be matched by a later admission of the same uuid.
        String entityKey = NativeComponentIdentity.entityKey(worldId, worldEpoch, uuidHigh, uuidLow,
            generation, identity.updateTick());
        String stageKey = rowKey + "|wave=" + component.wave.waveId();
        ServerLevel level = phase.level;
        NativePathNode.Plan attempt;
        try {
            attempt = NativePathNode.plan(level, mob);
        } catch (RuntimeException absent) {
            attempt = null;
        }
        boolean ordinary = false;
        if (attempt == null) {
            try {
                attempt = NativePathNode.planStartSearch(level, mob);
            } catch (RuntimeException absent) {
                attempt = null;
            }
            ordinary = attempt != null;
        }
        NativePathTerrain.Coverage terrain = null;
        io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.ReadLease terrainLease = null;
        if (attempt != null) {
            terrain = NativePathTerrain.cover(attempt.request().region(), worldId, worldEpoch,
                registry, NativePathTerrain.levelSource(level));
            if (terrain.usable()) {
                terrainLease = registry.acquireRead(terrain.domains(), worldEpoch);
                if (terrainLease == null || !terrain.stillValid()) {
                    if (terrainLease != null) {
                        terrainLease.close();
                        terrainLease = null;
                    }
                    terrain = null;
                }
            } else {
                terrain = null;
            }
            if (terrain == null) {
                attempt = null;
                ordinary = false;
                terrain = null;
            }
        }
        java.util.List<NativeNeighborStage.Sample> samples = null;
        if (neighbourSensorDue(mob)) {
            net.minecraft.world.phys.AABB bounds = mob.getBoundingBox().inflate(16.0D, 16.0D, 16.0D);
            java.util.List<net.minecraft.world.entity.LivingEntity> raw =
                level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, bounds,
                    candidate -> candidate != mob && candidate.isAlive());
            if (!raw.isEmpty()) {
                samples = new java.util.ArrayList<>(raw.size());
                for (net.minecraft.world.entity.LivingEntity neighbour : raw) {
                    double dx = neighbour.getX() - mob.getX();
                    double dy = neighbour.getY() - mob.getY();
                    double dz = neighbour.getZ() - mob.getZ();
                    samples.add(new NativeNeighborStage.Sample(neighbour, dx * dx + dy * dy + dz * dz,
                        neighbour.getType() == net.minecraft.world.entity.EntityType.PLAYER));
                }
            }
        }
        if (attempt == null && samples == null) {
            // Nothing safe to read: release any lease already taken and keep the whole-body path.
            if (terrainLease != null) {
                terrainLease.close();
            }
            return null;
        }
        // The actor's own read right was retained by the caller for every declared row; only the
        // terrain coverage is retained here, and only now that the read will really be issued.
        if (terrainLease != null) {
            component.wave.retainReadLease(terrainLease);
        }
        final NativePathNode.Plan frozenPlan = attempt;
        final NativePathTerrain.Coverage frozenTerrain = terrain;
        final java.util.List<NativeNeighborStage.Sample> frozenSamples = samples;
        EntityRowIdentity entityIdentity = new EntityRowIdentity(worldId, worldEpoch, uuidHigh,
            uuidLow, mob.getId(), identity.updateTick());
        component.wave.issue(rowKey, seat, entityIdentity, generation,
            snapshot(mob, entityIdentity, generation, worldId), () -> {
                Path path = frozenPlan == null ? null : NativePathNode.search(frozenPlan, frozenTerrain);
                if (frozenSamples != null) {
                    java.util.List<NativeNeighborStage.Sample> ordered =
                        NativeNeighborStage.orderFrozen(frozenSamples);
                    NativeNeighborStage.stage(stageKey, NativeNeighborStage.entities(ordered));
                    NativeGoalStage.stage(stageKey,
                        NativeNeighborStage.playersWithin(ordered, 16.0D));
                }
                return path;
            });
        return new Component.Issued(entityKey, rowKey, stageKey, seat, domain, frozenPlan,
            frozenTerrain, ordinary);
    }

    private static int seatOf(io.izzel.arclight.common.prts.kernel.plan.TickPlan plan, String worldId,
                              String domain) {
        for (io.izzel.arclight.common.prts.kernel.plan.TickPlan.CommitStep step : plan.commitOrder()) {
            if (step.worldId().equals(worldId) && step.domainId().equals("entity")
                && step.nodeKey().equals(domain)) {
                return step.position();
            }
        }
        return -1;
    }

    private static LiveRowSnapshot snapshot(Mob mob, EntityRowIdentity identity, long generation,
                                            String worldId) {
        var motion = mob.getDeltaMovement();
        return new LiveRowSnapshot(identity, generation, 0L, mob.getX(), mob.getY(), mob.getZ(),
            mob.getYRot(), mob.getXRot(), motion.x, motion.y, motion.z, READ_GROUPS);
    }

    private static boolean neighbourSensorDue(Mob mob) {
        net.minecraft.world.entity.ai.Brain<?> brain = mob.getBrain();
        if (!(brain instanceof PrtsBrainSensorsAccessor access)) {
            return false;
        }
        for (java.util.Map.Entry<SensorType<? extends net.minecraft.world.entity.ai.sensing.Sensor<?>>,
            net.minecraft.world.entity.ai.sensing.Sensor<?>> entry : access.prts$sensors().entrySet()) {
            if (entry.getKey() == SensorType.NEAREST_LIVING_ENTITIES
                && entry.getValue() instanceof PrtsSensorTickAccessor sensor
                && sensor.prts$timeToTick() <= 1L) {
                return true;
            }
        }
        return false;
    }

    /** The outcome of one tail drain: a clean completion, a faulted completion, or a real pending
     * obligation that this tick could not close within its budget. */
    enum ComponentStatus { COMPLETED_CLEAN, COMPLETED_FAULT, PENDING }

    /** How the tail start ended: nothing submitted, started cleanly, or the executor threw after it
     * may already have submitted the read/owner nodes (a partial start that must fault-settle). */
    enum StartStatus { NOT_STARTED, STARTED, PARTIAL_START_FAILURE }

    /**
     * Opens the tail: sets the real controlled rows and admissions, then drains only the owner tasks
     * that are ready right now. Each ready task may enqueue its successors, also run in this finite
     * drain, but the call never waits for a read or a worker and never blocks the host. A component
     * that is not settled is a real pending obligation: it keeps its leases and component reference,
     * fails the FULL window, and the next tail services whatever became ready. No physical task is
     * cancelled and no settle is fabricated.
     */
    static ComponentStatus finishComponent(Component component,
                                   java.util.List<ServerThreadOwnerPhase.DeferredRow> controlled,
                                   java.util.Map<ServerThreadOwnerPhase.DeferredRow,
                                       OwnerControlledWrite.Admission> admissions) {
        if (component == null) {
            return ComponentStatus.COMPLETED_CLEAN;
        }
        component.controlled = java.util.List.copyOf(controlled);
        component.admissions = admissions;
        component.tailReady = true;
        component.parentRunning();
        component.resumeTail();
        OwnerHostEventDispatch.service();
        if (component.settled) {
            return component.faulted ? ComponentStatus.COMPLETED_FAULT
                : ComponentStatus.COMPLETED_CLEAN;
        }
        component.parentWaiting();
        // Not settled yet is not by itself overdue: only the real phase-start + 50ms deadline makes
        // the FULL window fail. Expiring the read nodes before any effect is fault-safe (not FULL)
        // and stops a stuck read from owning the actor past its budget.
        if (System.nanoTime() >= component.deadlineNanos) {
            component.faulted = true;
            component.overdue = true;
            component.expireOverdue();
        }
        return ComponentStatus.PENDING;
    }

    /** Resumes and drains, once, the ready chain of every pending component; never waits. */
    static void servicePending(MinecraftServer server) {
        for (Component component : PENDING_COMPONENTS) {
            if (!component.settled && component.tailReady) {
                component.parentRunning();
                component.resumeTail();
                OwnerHostEventDispatch.service();
                if (server != null) {
                    ServerThreadOwnerPhase.drainHostQueue(server);
                }
                if (!component.settled) {
                    component.parentWaiting();
                }
            }
        }
    }

    static void prepareStop() {
        for (Component component : PENDING_COMPONENTS) {
            if (component.settled || component.tailReady) {
                continue;
            }
            component.faulted = true;
            component.overdue = true;
            component.tailReady = true;
            component.expireOverdue();
        }
    }

    /** Whether the runtime still owes a physical read or an owner-side settlement. */
    static boolean hasPendingComponents() {
        for (Component component : PENDING_COMPONENTS) {
            if (!component.settled) {
                return true;
            }
        }
        return false;
    }

    /** Whether a physically closed component still retains an unresolved effect or original update. */
    static boolean hasRetainedObligations() {
        return !RETAINED_FAULTS.isEmpty();
    }

    /** Whether this world still owes an unsettled component; a new tick must not start a second
     * read component for the same world while one is pending. */
    static boolean hasPendingComponent(String worldId) {
        for (Component component : PENDING_COMPONENTS) {
            if (!component.settled && component.worldId.equals(worldId)) {
                return true;
            }
        }
        return false;
    }

    /** Whether any unsettled component still owns this exact object's read right, so the host must
     * not tick the same actor again while the obligation is live. The logical tick is excluded on
     * purpose: the actor keeps owing across ticks until its component physically releases. */
    static boolean owns(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                        long generation) {
        String prefix = NativeComponentIdentity.objectPrefix(worldId, worldEpoch, uuidHigh,
            uuidLow, generation);
        for (Component component : PENDING_COMPONENTS) {
            if (component.settled || !component.worldId.equals(worldId)) {
                continue;
            }
            for (String key : component.order) {
                if (NativeComponentIdentity.matchesObject(key, prefix)) {
                    return true;
                }
            }
        }
        for (Component component : RETAINED_FAULTS) {
            if (!component.worldId.equals(worldId)) {
                continue;
            }
            for (String key : component.order) {
                if (NativeComponentIdentity.matchesObject(key, prefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether the frozen graph declares this actor's exact object write to the expected site. A
     * candidate is created only for a matched declaration; an unmatched row is refused. */
    static boolean declaredActor(io.izzel.arclight.common.prts.kernel.jobs.JobGraph graph,
                                 String expectedNodeKey, String worldId, String domainId,
                                 String siteId) {
        if (graph == null || expectedNodeKey == null || worldId == null || domainId == null
            || siteId == null) {
            return false;
        }
        for (var node : graph.nodes()) {
            // Only the exact frozen node may authorize its own actor domain; the node key must be
            // the domain id as well, so another node declaring the same demand cannot grant it.
            if (!worldId.equals(node.worldId()) || !expectedNodeKey.equals(node.key())
                || !domainId.equals(node.key())) {
                continue;
            }
            for (io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.OwnerDemand demand
                : node.ownerDemands()) {
                if (worldId.equals(demand.worldId())
                    && demand.level()
                        == io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT
                    && domainId.equals(demand.domainId())
                    && demand.holderKind()
                        == io.izzel.arclight.common.prts.kernel.auth.HolderKind.REGISTERED
                    && siteId.equals(demand.holderSiteId())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static NativeReadWave.Dispatch dispatch(SharedRuntime runtime) {
        return task -> {
            WorkerPool pool = runtime == null ? null : runtime.pool();
            if (pool == null || !pool.accepting()) {
                return null;
            }
            WorkerPool.GenericHandle handle = pool.submitGeneric(token -> task.run(),
                new NativeReadToken());
            return handle == null ? null : handle.future();
        };
    }

    /** Whether the villager's nearest-living sensor will actually tick this turn; staging an idle
     * sensor pays the scan with no consumer. Reads the frozen brain's sensor table on this thread. */
    private static boolean neighbourSensorDue(ServerThreadOwnerPhase.DeferredRow row) {
        net.minecraft.world.entity.ai.Brain<?> brain = row.mob().getBrain();
        if (!(brain instanceof PrtsBrainSensorsAccessor access)) {
            return false;
        }
        for (java.util.Map.Entry<SensorType<? extends net.minecraft.world.entity.ai.sensing.Sensor<?>>,
            net.minecraft.world.entity.ai.sensing.Sensor<?>> entry : access.prts$sensors().entrySet()) {
            if (entry.getKey() == SensorType.NEAREST_LIVING_ENTITIES
                && entry.getValue() instanceof PrtsSensorTickAccessor sensor
                // Sensor.tick decrements first, then fires and resets to scanRate; a stable sensor
                // therefore reads in [1, scanRate]. Due next tick means <= 1, not <= 0.
                && sensor.prts$timeToTick() <= 1L) {
                return true;
            }
        }
        return false;
    }

    private static String rowKey(ServerThreadOwnerPhase.DeferredRow row,
                                 OwnerControlledWrite.Admission admission) {
        return row.level().dimension().location() + "|" + admission.entry().nodeKey() + "|"
            + admission.entry().seat().position();
    }

    private static EntityRowIdentity identity(ServerThreadOwnerPhase.DeferredRow row) {
        ServerThreadOwnerPhase.RowIdentity known = row.phase().identities.get(row.entity().getId());
        String worldId = row.level().dimension().location().toString();
        if (known == null) {
            return new EntityRowIdentity(worldId, 0L, 0L, 0L, row.entity().getId(),
                row.mob().tickCount);
        }
        return new EntityRowIdentity(known.worldId(), known.worldEpoch(), known.uuidHigh(),
            known.uuidLow(), row.entity().getId(), known.updateTick());
    }

    private static long generation(ServerThreadOwnerPhase.DeferredRow row) {
        ServerThreadOwnerPhase.RowIdentity known = row.phase().identities.get(row.entity().getId());
        return known == null ? 0L : known.generation();
    }

    private static LiveRowSnapshot snapshot(ServerThreadOwnerPhase.DeferredRow row,
                                            EntityRowIdentity identity, long generation) {
        var mob = row.mob();
        var motion = mob.getDeltaMovement();
        return new LiveRowSnapshot(identity, generation, 0L, mob.getX(), mob.getY(), mob.getZ(),
            mob.getYRot(), mob.getXRot(), motion.x, motion.y, motion.z, READ_GROUPS);
    }

    static void record(NativeEntityEvidence totals, NativeReadWave.Witness witness,
                       NativeWritePump.Result result, int rows, int planned, int plannedOrdinary,
                       int comparedOrdinary, int mismatchOrdinary, int unusedOrdinary, long readNanos,
                       long planNanos, long tick) {
        int[] refusals = classify(witness);
        NativeEntityEvidence.Batch batch = new NativeEntityEvidence.Batch(tick, rows, planned,
            witness.ready(), rows - planned, refusals[0], refusals[1], refusals[2], refusals[3],
            witness.foreignWrites(), readNanos, result.pumped(), result.nanos(), planNanos,
            result.faulted(), plannedOrdinary, comparedOrdinary, mismatchOrdinary, unusedOrdinary);
        totals.add(batch);
        System.out.println(totals.sample(NativePathStage.hits())
            .line(result.faulted(), refusalSummary(witness)));
    }

    /** The planned ordinary searches the body never took: no search, a different request, or the
     * delayed guard. It is the part of the prediction that bought nothing. */
    static int unusedOrdinary(int plannedOrdinary, int comparedOrdinary) {
        return Math.max(0, plannedOrdinary - comparedOrdinary);
    }

    /** Splits the wave's per-row refusals into the evidence categories; no refusal code is added. */
    static int[] classify(NativeReadWave.Witness witness) {
        int fence = 0;
        int dispatch = 0;
        int notRun = 0;
        int failed = 0;
        for (String name : witness.refusals().values()) {
            NativeRowProgram.Refusal refusal;
            try {
                refusal = NativeRowProgram.Refusal.valueOf(name);
            } catch (IllegalArgumentException unknown) {
                failed++;
                continue;
            }
            switch (refusal) {
                case GUARD_WRITE, GUARD_EVENT, GUARD_HOST_CALLBACK, GUARD_DRAW, GUARD_CHUNK_DEMAND ->
                    fence++;
                case DISPATCH_REFUSED -> dispatch++;
                case NOT_RUN -> notRun++;
                default -> failed++;
            }
        }
        return new int[]{fence, dispatch, notRun, failed};
    }

    /** Writes the one stop summary; a process that never enabled the native path writes nothing. */
    static void stopSummary() {
        if (!NativeEntityPhase.enabled()) {
            return;
        }
        System.out.println(TOTALS.sample(NativePathStage.hits()).summary());
    }

    /** At most a few refusal reasons per line: a whole batch of refused rows must not print a wall. */
    private static String refusalSummary(NativeReadWave.Witness witness) {
        StringBuilder line = new StringBuilder();
        int printed = 0;
        for (Map.Entry<String, String> entry : witness.refusals().entrySet()) {
            if (printed == 8) {
                line.append(",(+").append(witness.refusals().size() - printed).append(")");
                break;
            }
            if (printed > 0) {
                line.append(',');
            }
            line.append(entry.getKey()).append('=').append(entry.getValue());
            printed++;
        }
        return line.toString();
    }

    /** Stops a queued read before entry; an already running read retains its completion obligation. */
    static final class NativeReadToken implements GenericCancel {
        private final java.util.concurrent.atomic.AtomicBoolean cancelled =
            new java.util.concurrent.atomic.AtomicBoolean();

        @Override
        public boolean cancelled() {
            return cancelled.get();
        }

        @Override
        public boolean cancel() {
            return cancelled.compareAndSet(false, true);
        }
    }
}