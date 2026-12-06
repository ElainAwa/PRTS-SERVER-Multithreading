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
                                 String primarySiteId) {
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
        if (module.versionSlots().peek(worldId, WriteLevel.REGION, "entity") != version) {
            return null;
        }
        IdentityWitness.Source source = module.commits().identitySource();
        long liveEpoch = source.liveWorldEpoch(worldId);
        CommitNamespaces.Namespace controllerNamespace = controller.reservations().controller();
        String primarySiteId = module.ownerContext().primarySite().siteId();
        return new PrepareContext(controller, plans, plan, planSequence, plans.lifecycle(),
            declarations, worldId, version, source, liveEpoch, controllerNamespace, primarySiteId);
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
            && module.versionSlots().peek(context.worldId(), WriteLevel.REGION, "entity")
                == context.version()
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
        java.util.UUID uuid = entity.getUUID();
        long uuidHigh = uuid.getMostSignificantBits();
        long uuidLow = uuid.getLeastSignificantBits();
        EntityObjectGenerations.Entry genEntry = EntityObjectGenerations.shared()
            .entryOf(worldId, uuid);
        long generation = genEntry == null ? 0L : genEntry.generation();
        String domain = genEntry != null ? genEntry.entityStateKey()
            : FrozenDeclarations.ENTITY_STATE_PREFIX + uuidHigh + ":" + uuidLow + ":0";
        var step = context.plans().resolveIn(context.planSequence(), context.planLifecycle(),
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
        IdentityWitness.Authorization authorization = context.source().liveAuthorization(
            context.planSequence(), context.controllerNamespace(), worldId, "entity", domain);
        if (!authorization.admitted() || authorization.source().generation() != context.version()) {
            return null;
        }
        ServerThreadOwnerPhase.RowIdentity identity = ServerThreadOwnerPhase.frozenIdentity(entity);
        if (identity == null || !worldId.equals(identity.worldId())
            || identity.uuidHigh() != uuidHigh || identity.uuidLow() != uuidLow
            || identity.generation() != generation) {
            // The frozen identity must name this exact object and generation: a reused numeric id
            // or a moved generation is a pre-effect refusal, never a new identity.
            return null;
        }
        return entry;
    }

    /** Prepares one controlled admission against a per-tick world context, preserving every per-row
     * identity, generation, declaration and authorization check. */
    public static Admission prepare(PrepareContext context, Entity entity) {
        FrozenDeclarations.Entry entry = resolveAdmittedEntry(context, entity);
        if (entry == null) {
            return null;
        }
        ServerThreadOwnerPhase.RowIdentity identity = ServerThreadOwnerPhase.frozenIdentity(entity);
        String domain = entry.nodeKey();
        long effectRef = EFFECT_REFS.getAndIncrement();
        EffectStore.Effect published = effect(effectRef, "published");
        EffectStore.Effect partial = effect(effectRef, "partial");
        EffectStore.Effect failed = effect(effectRef, "failed");
        CommitNamespaces.Namespace producer = new CommitNamespaces.Namespace(
            context.primarySiteId(), CommitNamespaces.Lifetimes.mint(),
            context.controllerNamespace().resetEpoch(), CommitNamespaces.NO_THREAD);
        CommitTicket.ReserveRequest request = EffectRequestFactory.request(entry, context.version(),
            context.version(), (long) domain.hashCode(), CommitLog.Batch.Kind.APPLY, producer,
            context.controllerNamespace(), published, partial, failed).asPrepared();
        return new Admission(context.controller(), entry, request, published, partial, failed,
            context.version(), context.declarations(), identity);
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
        return new EffectStore.Effect(effectRef, OPERATION_KIND, outcome,
            List.of(EntityEffectPayload.placeholder()));
    }
}
