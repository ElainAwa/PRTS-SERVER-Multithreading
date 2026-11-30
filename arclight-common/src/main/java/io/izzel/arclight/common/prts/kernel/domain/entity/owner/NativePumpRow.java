/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathRequest;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathTerrain;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeWritePump;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeMoveStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathState;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.fixes.ownership.PrtsLivingEntityTickStateMixin;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.pathfinder.Path;

import java.util.List;

/** One deferred row whose body is split into two seat passes: phase A runs the original tick with
 * the later stages deferred, the collision-query wave closes, and phase B runs the deferred stages and publishes
 * the same ticket. The seat order and the original host stage order are unchanged. */
final class NativePumpRow implements NativeWritePump.Row {

    private static final String OPERATION_KIND = "entity-tick";

    private final ServerThreadOwnerPhase.DeferredRow row;
    private final OwnerControlledWrite.Admission admission;
    private final String stageKey;
    private final NativePathRequest request;
    private final Path stagedPath;
    private final boolean staged;
    private final boolean ordinary;
    private OwnerControlledExecution record;
    private final NativePathTerrain.Coverage terrain;
    private OwnerBodyLease writeLease;
    private EntityEffectPayload.Snapshot before;
    private boolean boundPath;
    private boolean boundNeighbours;
    private boolean boundGoals;
    private boolean executed;
    /** Whether this row ever began a ticket; a completed row clears {@link #record}, so the pump
     * asks this flag, never {@code record != null}, to know an effect may exist. */
    private boolean ticketBegan;
    private NativeMovePhaseContext.Control control;
    private List<Runnable> successors = List.of();
    /** The saved air position when the prefix stopped at the air cut; resumed in phase B. */
    private NativeAirFrame airFrame;
    private boolean airSuspended;

    NativePumpRow(ServerThreadOwnerPhase.DeferredRow row, OwnerControlledWrite.Admission admission,
                  String stageKey, NativePathRequest request, Path stagedPath, boolean staged,
                  boolean ordinary,
                  NativePathTerrain.Coverage terrain) {
        this.row = row;
        this.admission = admission;
        this.stageKey = stageKey;
        this.request = request;
        this.stagedPath = stagedPath;
        this.staged = staged && request != null;
        this.ordinary = ordinary;
        this.terrain = terrain;
    }

    static boolean stages(boolean staged, boolean ordinary, boolean delayedRecomputation) {
        return staged && (!ordinary || !delayedRecomputation);
    }

    private boolean delayedRecomputation() {
        return row.mob().getNavigation() instanceof NativePathState state
            && state.prts$hasDelayedRecomputation();
    }

    @Override
    public int seat() {
        return admission.entry().seat().position();
    }

    @Override
    public boolean readReady() {
        return staged;
    }

    @Override
    public boolean begin() {
        if (!(row.mob() instanceof LivingEntityAiStepStages)
            || !(row.mob() instanceof MobTickTailStages)
            || !(row.mob() instanceof PrtsLivingEntityTickStateMixin)) {
            throw new IllegalStateException("a split update requires its original native stages");
        }
        requireStage(row.mob().getClass(), "prts$aiStepLooting");
        requireStage(row.mob().getClass(), "prts$mobTickTail");
        requireStage(row.mob().getClass(), "prts$aiStepPhaseB");
        requireStage(row.mob().getClass(), "prts$tickTail");
        if (row.mob() instanceof net.minecraft.world.entity.AgeableMob) {
            requireStage(row.mob().getClass(), "prts$ageStepTail");
        }
        if (row.mob() instanceof net.minecraft.world.entity.animal.Animal) {
            requireStage(row.mob().getClass(), "prts$animalStepTail");
        }
        if (row.mob() instanceof net.minecraft.world.entity.npc.Villager) {
            requireStage(row.mob().getClass(), "prts$villagerTickTail");
        }
        String frozenDomain = frozenDomain(admission);
        if (frozenDomain == null || !frozenMatches(row, admission, frozenDomain)) {
            // The frozen identity no longer names this object: refuse before any ticket begins.
            ServerThreadOwnerPhase.notePreEffectRefusal(row);
            return false;
        }
        StageCounters.note("ownerBatchBody");
        CommitController controller = admission.controller();
        CommitController.BeginResult begin = controller.beginControl(admission.request());
        if (!begin.admitted()) {
            if (ServerThreadOwnerPhase.trace()) {
                System.out.println("[PRTS] owner-begin-refused seat=" + seat()
                    + " code=" + begin.code() + " diag=" + begin.diagnostic());
            }
            ServerThreadOwnerPhase.notePreEffectRefusal(row);
            return false;
        }
        record = new OwnerControlledExecution(row, admission, begin.ticket());
        ticketBegan = true;
        OwnerControlledExecution.register(record);
        record.bindPoiCapacity();
        return true;
    }

    static void requireStage(Class<?> type, String name) {
        try {
            var method = type.getMethod(name);
            if (method.getDeclaringClass().isInterface()
                || java.lang.reflect.Modifier.isAbstract(method.getModifiers())) {
                throw new IllegalStateException("a split update has no original stage: " + name);
            }
        } catch (NoSuchMethodException missing) {
            throw new IllegalStateException("a split update has no original stage: " + name, missing);
        }
    }

    /** Runs the prefix pass on the Server thread. The ticket stays open for phase B. */
    boolean applyPhaseA() {
        OwnerControlledExecution held = record;
        if (held == null) {
            throw new IllegalStateException("a pumped row has no begun ticket");
        }
        FrozenDeclarations.Entry entry = admission.entry();
        CommitTicket ticket = held.ticket;
        if (!ticket.batch().worldId().equals(entry.seat().worldId())
            || !ticket.batch().domainId().equals(entry.seat().domainId())
            || !ticket.batch().nodeKey().equals(entry.nodeKey())
            || ticket.identity().effectRef() != admission.published().effectRef()) {
            throw new IllegalStateException("a pumped ticket does not match its declaration");
        }
        long scope = 0L;
        boolean scopeEntered = false;
        boolean randomEntered = false;
        boolean programEntered = false;
        boolean phaseEntered = false;
        EntityEffectPayload.PoiCapacityPrefixes.Collector priorPoi =
            EntityEffectPayload.PoiCapacityPrefixes.activate(held.poiCapacity);
        try {
            String frozenDomain = frozenDomain(admission);
            if (frozenDomain == null || !frozenMatches(row, admission, frozenDomain)) {
                throw new IllegalStateException(
                    "the frozen actor identity drifted before its first effect");
            }
            writeLease = OwnerBodyLease.acquire(row.level(), row.entity(), row.phase().tick,
                row.hostStep(), frozenDomain);
            held.publishingLease = writeLease;
            scope = EntityTickOwnership.beginOwnerBodyScope(row.entity(),
                ServerThreadOwnerPhase.poiIdentity(row.phase(), row.entity()));
            scopeEntered = true;
            OwnerRandomContext.enter(row.level(), row.mob(), "entity");
            randomEntered = true;
            EntityUpdateProgramContext.begin(
                ServerThreadOwnerPhase.programIdentity(row.phase(), row.entity()));
            programEntered = true;
            NativeMovePhaseContext.beginPhaseA(row.mob());
            phaseEntered = true;
            held.witness.markEffectPossible();
            before = ServerThreadOwnerPhase.captureRow(row);
            boundPath = terrain != null
                && stages(staged, ordinary, staged && ordinary && delayedRecomputation());
            if (boundPath) {
                NativePathStage.bind(request, stagedPath, ordinary, terrain);
            }
            String key = rowKey();
            boundNeighbours = NativeNeighborStage.has(key);
            if (boundNeighbours) {
                NativeNeighborStage.bind(key);
            }
            boundGoals = NativeGoalStage.has(key);
            if (boundGoals) {
                NativeGoalStage.bind(key);
            }
            // The air cut only runs on a row with no staged read bound for this pass; a staged
            // path/sensor/goal result is consumed by the existing phase split so a suspended cut
            // can never strand an input the read wave already issued.
            NativeAirFrame boundAir = null;
            if (!boundPath && !boundNeighbours && !boundGoals && airCapable(row.mob())) {
                boundAir = NativeAirContinuation.bind(row.mob(), continuationFor(row.mob()));
            }
            try {
                executed = ServerThreadOwnerPhase.runWalkBody(row);
                successors = NativeMovePhaseContext.takeSuccessors();
                if (NativeMovePhaseContext.bound()
                    && row.mob() instanceof PrtsLivingEntityTickStateMixin state) {
                    control = new NativeMovePhaseContext.Control(
                        state.prts$xxa(), state.prts$zza(), state.prts$jumping());
                }
            } finally {
                if (boundAir != null) {
                    if (NativeAirContinuation.isSuspended(boundAir)) {
                        airFrame = boundAir;
                        airSuspended = true;
                    }
                    NativeAirContinuation.unbind(boundAir);
                }
                Throwable stagedCleanup = OwnerControlledWorkerScope.closeSteps(null,
                    boundGoals ? () -> NativeGoalStage.take() : null,
                    boundNeighbours ? () -> NativeNeighborStage.take() : null,
                    boundPath ? NativePathStage::unbind : null);
                if (stagedCleanup != null) {
                    held.cleanupFailure = stagedCleanup;
                }
            }
            return executed;
        } catch (Throwable failure) {
            held.bodyFailure = failure;
            if (held.effectRow == null) {
                held.effectRow = EntityEffectPayload.row(row.entity().getUUID(), "PARTIAL",
                    "unverified", held.poiCapacity.tokens());
            }
            return false;
        } finally {
            EntityEffectPayload.PoiCapacityPrefixes.restore(priorPoi);
            long acquiredScope = scope;
            Throwable cleanup = OwnerControlledWorkerScope.closeSteps(held.cleanupFailure,
                phaseEntered ? NativeMovePhaseContext::end : null,
                programEntered ? EntityUpdateProgramContext::end : null,
                randomEntered ? OwnerRandomContext::exit : null,
                scopeEntered ? () -> EntityTickOwnership.endOwnerBodyScope(acquiredScope) : null);
            held.cleanupFailure = cleanup;
        }
    }

    /** Whether this row still owns a ticket after its phase-A pass. */
    boolean begun() {
        return record != null;
    }

    /** Whether this row ever began a ticket, even after a completed row cleared its record. */
    boolean ticketBegan() {
        return ticketBegan;
    }

    /** Runs the successor pass, consumes the staged collision answer and publishes the ticket. */
    boolean applyPhaseB() {
        OwnerControlledExecution held = record;
        if (held == null || before == null) {
            throw new IllegalStateException("a pumped row has no phase-A result");
        }
        long scope = 0L;
        boolean scopeEntered = false;
        boolean randomEntered = false;
        boolean programEntered = false;
        boolean phaseEntered = false;
        EntityEffectPayload.PoiCapacityPrefixes.Collector priorPoi =
            EntityEffectPayload.PoiCapacityPrefixes.activate(held.poiCapacity);
        boolean failed = false;
        Throwable airFailure = null;
        try {
            scope = EntityTickOwnership.beginOwnerBodyScope(row.entity(),
                ServerThreadOwnerPhase.poiIdentity(row.phase(), row.entity()));
            scopeEntered = true;
            OwnerRandomContext.enter(row.level(), row.mob(), "entity");
            randomEntered = true;
            EntityUpdateProgramContext.begin(
                ServerThreadOwnerPhase.programIdentity(row.phase(), row.entity()));
            programEntered = true;
            NativeMovePhaseContext.beginPhaseB();
            phaseEntered = true;
            LivingEntity stages = row.mob();
            if (airSuspended) {
                airSuspended = false;
                NativeAirFrame frame = airFrame;
                airFrame = null;
                boolean resumed = NativeAirContinuation.resume(frame,
                    () -> net.neoforged.neoforge.common.CommonHooks.onLivingBreathe(
                        row.mob(), frame.consume(), frame.refill()));
                if (!resumed) {
                    airFailure = NativeAirContinuation.failure(frame);
                } else {
                    executed = executed && stages.isAlive();
                    // The prefix skipped the executed record; write it only now that the original
                    // suffix and every caller layer really ran.
                    RealEntityOwnerBody.completedSuspended((net.minecraft.world.entity.Mob) stages);
                }
            } else {
                String key = rowKey();
                boolean bindMove = NativeMoveStage.has(key);
                if (bindMove) {
                    NativeMoveStage.bind(key);
                }
                try {
                    NativeMovePhaseContext.Control control = this.control;
                    this.control = null;
                    if (control == null || !(stages instanceof PrtsLivingEntityTickStateMixin state)) {
                        throw new IllegalStateException("a split successor has no own control checkpoint");
                    }
                    state.prts$setXxa(control.xxa());
                    state.prts$setZza(control.zza());
                    state.prts$setJumping(control.jumping());
                    if (!(stages instanceof LivingEntityAiStepStages)
                        || !(stages instanceof MobTickTailStages)) {
                        throw new IllegalStateException("a split update has no extracted native successor");
                    }
                    List<Runnable> continuation = successors;
                    successors = List.of();
                    for (Runnable successor : continuation) {
                        successor.run();
                    }
                } finally {
                    NativeMoveStage.unbind();
                }
                executed = executed && stages.isAlive();
            }
            if (airFailure == null) {
                String changed = EntityEffectPayload.changedValues(before,
                    ServerThreadOwnerPhase.captureRow(row));
                held.effectRow = EntityEffectPayload.row(row.entity().getUUID(),
                    executed ? "PUBLISHED" : "FAILED", changed, held.poiCapacity.tokens());
                held.outcome = executed
                    ? new CommitTicket.Outcome(CommitTicket.Terminal.PUBLISHED, OPERATION_KIND,
                        List.of(held.effectRow), 1, "")
                    : new CommitTicket.Outcome(CommitTicket.Terminal.FAILED, OPERATION_KIND,
                        List.of(held.effectRow), 0, "");
            }
        } catch (Throwable failure) {
            failed = true;
            held.bodyFailure = failure;
            if (held.effectRow == null) {
                held.effectRow = EntityEffectPayload.row(row.entity().getUUID(), "PARTIAL",
                    "unverified", held.poiCapacity.tokens());
            }
        } finally {
            EntityEffectPayload.PoiCapacityPrefixes.restore(priorPoi);
            long acquiredScope = scope;
            Throwable cleanup = OwnerControlledWorkerScope.closeSteps(held.cleanupFailure,
                phaseEntered ? NativeMovePhaseContext::end : null,
                programEntered ? EntityUpdateProgramContext::end : null,
                randomEntered ? OwnerRandomContext::exit : null,
                scopeEntered ? () -> EntityTickOwnership.endOwnerBodyScope(acquiredScope) : null);
            held.cleanupFailure = cleanup;
        }
        if (airFailure != null) {
            // The owner must see the original native throwable, mapped to a partial effect, instead
            // of a swallowed false. The ticket is already marked PARTIAL above.
            held.bodyFailure = airFailure;
            if (held.effectRow == null) {
                held.effectRow = EntityEffectPayload.row(row.entity().getUUID(), "PARTIAL",
                    "unverified", held.poiCapacity.tokens());
            }
            throw airRuntime(airFailure);
        }
        return !failed && executed;
    }

    private static RuntimeException airRuntime(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        return failure instanceof RuntimeException runtime ? runtime
            : new RuntimeException("the resumed air stage failed", failure);
    }

    /** Only the fully extracted Villager chain is admitted; every other class keeps the host path. */
    private static boolean airCapable(LivingEntity mob) {
        return mob.getClass() == net.minecraft.world.entity.npc.Villager.class
            && mob instanceof NativeAirContinuation.BaseTickStage
            && mob instanceof NativeAirContinuation.EntityTickStage
            && mob instanceof NativeAirContinuation.LivingTickStage
            && mob instanceof MobTickTailStages
            && mob instanceof InheritedTickProgram.VillagerStage;
    }

    /**
     * The saved continuation chain of the exact Villager layers, innermost first. All five stages are
     * required by {@link #airCapable}; a missing one never reaches here and the row keeps the host
     * path instead of dropping a layer.
     */
    private static Runnable continuationFor(LivingEntity mob) {
        return () -> {
            ((NativeAirContinuation.BaseTickStage) mob).prts$baseTickAirSuffix(0);
            ((NativeAirContinuation.EntityTickStage) mob).prts$entityTickAfterBaseTick();
            // This region owns the original LivingEntity.tick tail program; running it under the
            // phase-B binding keeps that program inline instead of deferring it a second time.
            ((NativeAirContinuation.LivingTickStage) mob).prts$livingTickAfterSuper();
            MobTickTailProgram.run((net.minecraft.world.entity.Mob) mob);
            InheritedTickProgram.run((net.minecraft.world.entity.npc.Villager) mob);
        };
    }

    private String rowKey() {
        return stageKey;
    }

    /** The wave-scoped staging key of this row; the pump discards any leftover after the write. */
    String stageKey() {
        return stageKey;
    }

    @Override
    public boolean apply() {
        return applyPhaseA() && record.cleanupFailure == null && applyPhaseB();
    }

    @Override
    public void complete() {
        OwnerControlledExecution held = record;
        control = null;
        successors = List.of();
        airFrame = null;
        airSuspended = false;
        if (held == null) {
            return;
        }
        if (writeLease != null) {
            OwnerBodyLease lease = writeLease;
            try {
                if (held.witness.effectPossible() && (held.bodyFailure != null || held.cleanupFailure != null)) {
                    lease.isolate();
                    held.retainedLease = lease;
                    held.publishingLease = null;
                    writeLease = null;
                }
            } catch (RuntimeException | Error failure) {
                held.cleanupFailure = failure;
                throw failure;
            }
        }
        try {
            ServerThreadOwnerPhase.completeControlledExecution(held, true);
            if (writeLease != null && (held.stage == OwnerControlledExecution.Stage.OWNER_DONE
                || held.stage == OwnerControlledExecution.Stage.ABANDONED)) {
                writeLease.release();
                writeLease = null;
                held.publishingLease = null;
                OwnerControlledExecution.retire(held);
            }
        } catch (RuntimeException | Error failure) {
            if (writeLease != null) {
                held.cleanupFailure = failure;
                try {
                    writeLease.isolate();
                    held.retainedLease = writeLease;
                    held.publishingLease = null;
                    writeLease = null;
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        } finally {
            if (writeLease == null && (held.stage == OwnerControlledExecution.Stage.OWNER_DONE
                || held.stage == OwnerControlledExecution.Stage.ABANDONED)) {
                record = null;
            }
        }
    }
    private static String frozenDomain(OwnerControlledWrite.Admission admission) {
        ServerThreadOwnerPhase.RowIdentity identity =
            admission == null ? null : admission.identity();
        if (identity == null) {
            return null;
        }
        return io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations.ENTITY_STATE_PREFIX
            + identity.uuidHigh() + ":" + identity.uuidLow() + ":" + identity.generation();
    }

    private static boolean frozenMatches(ServerThreadOwnerPhase.DeferredRow row,
                                         OwnerControlledWrite.Admission admission,
                                         String frozenDomain) {
        ServerThreadOwnerPhase.RowIdentity identity = admission.identity();
        if (identity == null || !frozenDomain.equals(admission.entry().nodeKey())) {
            return false;
        }
        var entity = row.entity();
        if (entity.getUUID().getMostSignificantBits() != identity.uuidHigh()
            || entity.getUUID().getLeastSignificantBits() != identity.uuidLow()) {
            return false;
        }
        String worldId = row.level().dimension().location().toString();
        if (!worldId.equals(identity.worldId())) {
            return false;
        }
        long liveGeneration = io.izzel.arclight.common.prts.kernel.domain.entity
            .EntityObjectGenerations.shared().generationOf(worldId, identity.uuidHigh(),
                identity.uuidLow());
        return liveGeneration == identity.generation();
    }
}
