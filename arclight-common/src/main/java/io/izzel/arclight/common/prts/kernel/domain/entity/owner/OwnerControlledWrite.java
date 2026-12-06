/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.auth.WriteLevel;
import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitLog;
import io.izzel.arclight.common.prts.kernel.commit.CommitNamespaces;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.EffectRequestFactory;
import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.commit.IdentityWitness;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations;
import io.izzel.arclight.common.prts.kernel.plan.TickPlan;
import io.izzel.arclight.common.prts.kernel.wiring.OwnerNativeCommitBinding;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** The controlled write of one due entity row on the host owner thread: the same frozen declaration
 * gives the seat, the chain's own grant gives the version and the authorization generation, and the
 * real walk body runs inside the controller's publish action. A row without that chain-ready state
 * is not admitted here, so it is handled by the host at the original call site instead. */
public final class OwnerControlledWrite {

    private static final AtomicLong EFFECT_REFS = new AtomicLong(1L);

    private static final String OPERATION_KIND = "entity-tick";
    private static final List<String> PLACEHOLDER_ROWS = List.of(EntityEffectPayload.placeholder());
    private static final io.izzel.arclight.common.prts.kernel.generic.GenericCancel NO_CANCEL =
        new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
            @Override
            public boolean cancelled() {
                return false;
            }

            @Override
            public boolean cancel() {
                return false;
            }
        };

    public record Admission(CommitController controller, FrozenDeclarations.Entry entry,
                            CommitTicket.ReserveRequest request, EffectStore.Effect published,
                            EffectStore.Effect partial, EffectStore.Effect failed,
                            long expectedVersion, FrozenDeclarations declarations,
                            ServerThreadOwnerPhase.RowIdentity identity) {

        /** A row without captured declarations or identity, used by tests and pre-plan paths. */
        public Admission(CommitController controller, FrozenDeclarations.Entry entry,
                         CommitTicket.ReserveRequest request, EffectStore.Effect published,
                         EffectStore.Effect partial, EffectStore.Effect failed,
                         long expectedVersion) {
            this(controller, entry, request, published, partial, failed, expectedVersion, null, null);
        }
    }

    private OwnerControlledWrite() {
    }

    /** Per-world, per-tick invariant snapshot shared across one controlled batch prepare pass. */
    public record PrepareContext(CommitController controller,
                                 io.izzel.arclight.common.prts.kernel.plan.TickPlanStore plans,
                                 TickPlan plan, long planSequence, long planLifecycle,
                                 FrozenDeclarations declarations, String worldId, long version,
                                 IdentityWitness.Source source, long liveEpoch,
                                 CommitNamespaces.Namespace controllerNamespace,
                                 String primarySiteId,
                                 java.util.Map<String, io.izzel.arclight.common.prts.kernel.plan.TickPlanStore.StepRef> entitySteps,
                                 io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain regionDomain) {
    }

    /** Captures the per-world invariants for one batch of controlled entity admissions, or null when
     * the commit chain, plan, declarations or region grant are not ready. */
    public static PrepareContext prepareContext(ServerLevel level) {
        if (level == null) {
            return null;
        }
        KernelModule module = KernelModule.instance();
        CommitController controller = module.commitController();
        if (controller == null || !controller.executable()) {
            return null;
        }
        var plans = module.plans();
        TickPlan plan = plans.latest();
        FrozenDeclarations declarations = module.declarations();
        if (plan == null || declarations == null) {
            return null;
        }
        String worldId = level.dimension().location().toString();
        long planSequence = plan.planSequence();
        Long granted = module.versionSlots().grantedFor(planSequence, worldId,
            WriteLevel.REGION, "entity");
        if (granted == null || granted <= 0L) {
            return null;
        }
        long version = granted;
        var regionDomain = new io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain(
            worldId, WriteLevel.REGION, "entity");
        if (module.versionSlots().peek(regionDomain) != version) {
            return null;
        }
        IdentityWitness.Source source = module.commits().identitySource();
        long liveEpoch = source.liveWorldEpoch(worldId);
        CommitNamespaces.Namespace controllerNamespace = controller.reservations().controller();
        IdentityWitness.Authorization authorization = source.liveAuthorization(
            planSequence, controllerNamespace, worldId, "entity", "");
        if (!authorization.admitted() || authorization.source().generation() != version) {
            return null;
        }
        String primarySiteId = module.ownerContext().primarySite().siteId();
        long lifecycle = plans.lifecycle();
        var entitySteps = plans.resolveDomainMap(planSequence, lifecycle, worldId, "entity");
        return new PrepareContext(controller, plans, plan, planSequence, lifecycle,
            declarations, worldId, version, source, liveEpoch, controllerNamespace, primarySiteId,
            entitySteps, regionDomain);
    }

    /** The admission for this row, or null when the chain, the plan, the declaration or the grant is
     * not ready: null is a pre-effect refusal and the host keeps the row. */
    public static Admission prepare(ServerLevel level, Entity entity) {
        PrepareContext context = prepareContext(level);
        return context == null ? null : prepare(context, entity);
    }

    /** Whether a cached per-world context still matches the live plan, declarations, version slot
     * and world incarnation. */
    public static boolean contextCurrent(PrepareContext context) {
        if (context == null) {
            return false;
        }
        KernelModule module = KernelModule.instance();
        return module.plans().latest() == context.plan()
            && module.declarations() == context.declarations()
            && module.versionSlots().peek(context.regionDomain()) == context.version()
            && context.source().liveWorldEpoch(context.worldId()) == context.liveEpoch();
    }

    /** Lightweight admission check with the exact same validation rules as {@link #prepare},
     * without allocating effect placeholders, namespaces or reserve requests. */
    public static boolean canPrepare(PrepareContext context, Entity entity) {
        return resolveAdmittedEntry(context, entity) != null;
    }

    private static FrozenDeclarations.Entry resolveAdmittedEntry(PrepareContext context,
                                                                 Entity entity) {
        if (context == null || entity == null) {
            return null;
        }
        String worldId = context.worldId();
        ServerThreadOwnerPhase.RowIdentity identity = ServerThreadOwnerPhase.frozenIdentity(entity);
        if (identity == null || !worldId.equals(identity.worldId())) {
            return null;
        }
        java.util.UUID uuid = entity.getUUID();
        long uuidHigh = uuid.getMostSignificantBits();
        long uuidLow = uuid.getLeastSignificantBits();
        EntityObjectGenerations.Entry genEntry = identity.genEntry();
        if (genEntry == null) {
            genEntry = EntityObjectGenerations.shared().entryForEntity(worldId, entity.getId(),
                uuid);
        }
        long generation = genEntry == null ? 0L : genEntry.generation();
        if (identity.uuidHigh() != uuidHigh || identity.uuidLow() != uuidLow
            || identity.generation() != generation) {
            // The frozen identity must name this exact object and generation: a reused numeric id
            // or a moved generation is a pre-effect refusal, never a new identity.
            return null;
        }
        String domain = genEntry != null ? genEntry.entityStateKey()
            : FrozenDeclarations.ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":0";
        var entitySteps = context.entitySteps();
        var step = entitySteps != null ? entitySteps.get(domain)
            : context.plans().resolveIn(context.planSequence(), context.planLifecycle(),
                worldId, "entity", domain);
        if (step == null || step.position() < 0) {
            return null;
        }
        FrozenDeclarations.Entry entry = context.declarations().entryAt(
            new FrozenDeclarations.Seat(worldId, "entity", context.planSequence(), step.position()));
        if (entry == null || entry.kind() != FrozenDeclarations.TargetKind.ENTITY) {
            return null;
        }
        if (context.liveEpoch() != entry.worldEpoch()) {
            return null;
        }
        return entry;
    }

    /** Prepares one controlled admission against a per-tick world context, preserving every per-row
     * identity, generation, declaration and authorization check. */
    public static Admission prepare(PrepareContext context, Entity entity) {
        ServerThreadOwnerPhase.RowIdentity identity = ServerThreadOwnerPhase.frozenIdentity(entity);
        return prepareWithIdentity(context, entity, identity);
    }

    static Admission prepareWithIdentity(PrepareContext context, Entity entity,
                                         ServerThreadOwnerPhase.RowIdentity identity) {
        return prepareWithIdentity(context, entity, identity, 0L, 0L, 0);
    }

    private static Admission prepareWithIdentity(PrepareContext context, Entity entity,
                                                 ServerThreadOwnerPhase.RowIdentity identity,
                                                 long baseEffectRef, long baseProducerLifetime,
                                                 int rangeCount) {
        FrozenDeclarations.Entry entry = resolveAdmittedEntryWithIdentity(context, entity, identity);
        if (entry == null) {
            return null;
        }
        String domain = entry.nodeKey();
        int seatPos = entry.seat().position();
        boolean inRange = rangeCount > 0 && seatPos >= 0 && seatPos < rangeCount;
        long effectRef = inRange ? baseEffectRef + seatPos : EFFECT_REFS.getAndIncrement();
        long producerLifetime = inRange
            ? baseProducerLifetime + seatPos : CommitNamespaces.Lifetimes.mint();
        EffectStore.Effect published = effect(effectRef, "published");
        EffectStore.Effect partial = effect(effectRef, "partial");
        EffectStore.Effect failed = effect(effectRef, "failed");
        CommitNamespaces.Namespace producer = new CommitNamespaces.Namespace(
            context.primarySiteId(), producerLifetime,
            context.controllerNamespace().resetEpoch(), CommitNamespaces.NO_THREAD);
        CommitTicket.ReserveRequest request = EffectRequestFactory.requestPrepared(entry,
            context.version(), context.version(), (long) domain.hashCode(),
            CommitLog.Batch.Kind.APPLY, producer, context.controllerNamespace(),
            published, partial, failed);
        return new Admission(context.controller(), entry, request, published, partial, failed,
            context.version(), context.declarations(), identity);
    }

    /** Pre-builds admissions for all declared rows across the worker pool so the host tick pass
     * avoids serial per-row reservation construction on the server thread. */
    static void prepareBatchParallel(PrepareContext context,
                                     List<net.minecraft.world.entity.Mob> declared,
                                     ServerThreadOwnerPhase.FastEntityIdMap<ServerThreadOwnerPhase.RowIdentity> identities,
                                     io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool,
                                     ServerThreadOwnerPhase.FastEntityIdMap<Admission> out) {
        int count = declared.size();
        if (context == null || count == 0) {
            return;
        }
        // Reserve one contiguous range indexed by seat position so EffectStore accesses remain
        // sequential in seat order and parallel workers avoid atomic counter contention.
        long baseEffectRef = EFFECT_REFS.getAndAdd(count);
        long baseProducerLifetime = CommitNamespaces.Lifetimes.mintRange(count);
        Admission[] built = new Admission[count];
        if (count >= 256 && pool != null && pool.accepting() && pool.count() > 1) {
            pool.parallelFor(count, 256, (from, to) -> {
                for (int i = from; i < to; i++) {
                    net.minecraft.world.entity.Mob mob = declared.get(i);
                    built[i] = prepareWithIdentity(context, mob, identities.get(mob.getId()),
                        baseEffectRef, baseProducerLifetime, count);
                }
            });
        } else {
            for (int i = 0; i < count; i++) {
                net.minecraft.world.entity.Mob mob = declared.get(i);
                built[i] = prepareWithIdentity(context, mob, identities.get(mob.getId()),
                    baseEffectRef, baseProducerLifetime, count);
            }
        }
        for (int i = 0; i < count; i++) {
            Admission admission = built[i];
            if (admission != null) {
                out.put(declared.get(i).getId(), admission);
            }
        }
    }

    private static FrozenDeclarations.Entry resolveAdmittedEntryWithIdentity(
            PrepareContext context, Entity entity, ServerThreadOwnerPhase.RowIdentity identity) {
        if (context == null || entity == null || identity == null) {
            return null;
        }
        String worldId = context.worldId();
        if (!worldId.equals(identity.worldId())) {
            return null;
        }
        java.util.UUID uuid = entity.getUUID();
        long uuidHigh = uuid.getMostSignificantBits();
        long uuidLow = uuid.getLeastSignificantBits();
        EntityObjectGenerations.Entry genEntry = identity.genEntry();
        if (genEntry == null) {
            genEntry = EntityObjectGenerations.shared().entryForEntity(worldId, entity.getId(),
                uuid);
        }
        long generation = genEntry == null ? 0L : genEntry.generation();
        if (identity.uuidHigh() != uuidHigh || identity.uuidLow() != uuidLow
            || identity.generation() != generation) {
            return null;
        }
        String domain = genEntry != null ? genEntry.entityStateKey()
            : FrozenDeclarations.ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":0";
        var entitySteps = context.entitySteps();
        var step = entitySteps != null ? entitySteps.get(domain)
            : context.plans().resolveIn(context.planSequence(), context.planLifecycle(),
                worldId, "entity", domain);
        if (step == null || step.position() < 0) {
            return null;
        }
        FrozenDeclarations.Entry entry = context.declarations().entryAt(
            new FrozenDeclarations.Seat(worldId, "entity", context.planSequence(), step.position()));
        if (entry == null || entry.kind() != FrozenDeclarations.TargetKind.ENTITY) {
            return null;
        }
        if (context.liveEpoch() != entry.worldEpoch()) {
            return null;
        }
        return entry;
    }

    /** Runs the real walk body inside the controller's publish action on this thread. */
    public static CommitController.SubmitResult run(ServerLevel level, Villager villager,
                                                     Admission admission,
                                                     OwnerNativeCommitBinding binding) {
        boolean[] executed = new boolean[1];
        RuntimeException[] failure = new RuntimeException[1];
        OwnerNativeCommitBinding.Fragment fragment = ticket -> {
            if (!ticket.worldId().equals(admission.entry().seat().worldId())
                || !ticket.domainId().equals(admission.entry().seat().domainId())
                || !ticket.nodeKey().equals(admission.entry().nodeKey())
                || ticket.effectRef() != admission.published().effectRef()) {
                throw new IllegalStateException(
                    "the controller published a ticket this declaration did not admit");
            }
            try {
                executed[0] = RealEntityOwnerBody.runWalkOnServer(level, villager);
                return executed[0] ? outcome(CommitTicket.Terminal.PUBLISHED, admission.published())
                    : outcome(CommitTicket.Terminal.FAILED, admission.failed());
            } catch (RuntimeException thrown) {
                failure[0] = thrown;
                return outcome(CommitTicket.Terminal.PARTIAL, admission.partial());
            }
        };
        CommitController.SubmitResult result = binding.submit(admission.controller(),
            admission.request(), fragment);
        if (failure[0] != null) {
            throw failure[0];
        }
        return result;
    }

    /** Runs the real walk body for an already begun controlled ticket and maps it to an outcome;
     * the caller writes that outcome through finishControl and must not submit another reservation. */
    static CommitTicket.Outcome runBodyOnOwner(ServerLevel level, Villager villager,
                                               Admission admission) {
        boolean executed = RealEntityOwnerBody.runWalkOnServer(level, villager);
        return executed ? outcome(CommitTicket.Terminal.PUBLISHED, admission.published())
            : outcome(CommitTicket.Terminal.FAILED, admission.failed());
    }

    /** The outcome shape for a begun ticket whose body failed after it started. */
    static CommitTicket.Outcome partialOutcome(Admission admission) {
        return outcome(CommitTicket.Terminal.PARTIAL, admission.partial());
    }

    /** The published outcome of one declared program span. */
    static CommitTicket.Outcome publishedOutcome(Admission admission) {
        return outcome(CommitTicket.Terminal.PUBLISHED, admission.published());
    }

    private static CommitTicket.Outcome outcome(CommitTicket.Terminal terminal,
                                                EffectStore.Effect effect) {
        return new CommitTicket.Outcome(terminal, OPERATION_KIND,
            EffectStore.normalizedRows(effect.rows()), terminal == CommitTicket.Terminal.PUBLISHED
                ? 1 : 0, "");
    }

    private static EffectStore.Effect effect(long effectRef, String outcome) {
        return new EffectStore.Effect(effectRef, OPERATION_KIND, outcome, PLACEHOLDER_ROWS);
    }
}
