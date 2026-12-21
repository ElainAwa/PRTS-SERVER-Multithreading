/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.PipelineWriteClaims;
import io.izzel.arclight.common.prts.kernel.SendDelayAction;
import io.izzel.arclight.common.prts.kernel.OwnerGrantPoint;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry;
import io.izzel.arclight.common.prts.kernel.auth.WriteLedger;
import io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots;
import io.izzel.arclight.common.prts.kernel.codes.DegradeLevel;
import io.izzel.arclight.common.prts.kernel.codes.RejectCode;
import io.izzel.arclight.common.prts.kernel.codes.RejectTrigger;
import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitLog;
import io.izzel.arclight.common.prts.kernel.commit.CommitReservation;
import io.izzel.arclight.common.prts.kernel.commit.CommitRing;
import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.shares.WorldResChildBudget;
import io.izzel.arclight.common.prts.support.PrtsChunkFlow;
import io.izzel.arclight.common.prts.support.PrtsChunkMaterialization;
import io.izzel.arclight.common.prts.support.PrtsLoadWatcher;
import io.izzel.arclight.common.prts.support.PrtsPipelineRows;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.jobs.JobScheduler;
import io.izzel.arclight.common.prts.kernel.jobs.PipelineRoundJobs;
import io.izzel.arclight.common.prts.kernel.jobs.RecomputeUnbounded;
import io.izzel.arclight.common.prts.kernel.jobs.ShareMeterPoint;
import io.izzel.arclight.common.prts.kernel.plan.TickPlan;
import io.izzel.arclight.common.prts.kernel.plan.TickPlanStore;
import io.izzel.arclight.common.prts.kernel.degrade.DegradeLadder;
import io.izzel.arclight.common.prts.kernel.exits.DualExits;
import io.izzel.arclight.common.prts.kernel.safety.SafetyNet;
import io.izzel.arclight.common.prts.kernel.safety.ZeroEffectDetector;
import io.izzel.arclight.common.prts.kernel.DomainReadings;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityQueryReadings;
import io.izzel.arclight.common.prts.kernel.KernelDomain;
import io.izzel.arclight.common.prts.kernel.intent.CommitSegment;
import io.izzel.arclight.common.prts.kernel.intent.IntentQueue;
import io.izzel.arclight.common.prts.kernel.meter.SelfTimers.MeterWindow;
import io.izzel.arclight.common.prts.kernel.quota.DeviceTickDeferral;
import io.izzel.arclight.common.prts.kernel.meter.SelfClass;
import io.izzel.arclight.common.prts.kernel.meter.SelfTimers.SelfRow;
import io.izzel.arclight.common.prts.kernel.meter.SelfTimers;
import io.izzel.arclight.common.prts.kernel.shares.BudgetStateMachine;
import io.izzel.arclight.common.prts.kernel.shares.SharePlanner.ConservationCheck;
import io.izzel.arclight.common.prts.kernel.shares.OverrunRecord;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import io.izzel.arclight.common.prts.kernel.shares.ShareMeter;
import io.izzel.arclight.common.prts.kernel.shares.SharePlanner;
import io.izzel.arclight.common.prts.kernel.shares.ShareTable;
import io.izzel.arclight.common.prts.kernel.sites.WorldWriteGuard.WriteDecision;
import io.izzel.arclight.common.prts.kernel.sites.WriteClaimTable;
import io.izzel.arclight.common.prts.kernel.sites.WritePath;
import io.izzel.arclight.common.prts.kernel.sites.WriteControlledSlots;
import io.izzel.arclight.common.prts.kernel.sites.WritePathCounters;
import io.izzel.arclight.common.prts.kernel.sites.WorldEpochs;
import io.izzel.arclight.common.prts.kernel.sites.WorldSetReadout;
import io.izzel.arclight.common.prts.kernel.sites.WorldWriteGuard;
import io.izzel.arclight.common.prts.kernel.auth.HolderKind;
import io.izzel.arclight.common.prts.kernel.codes.WriteDisposition;
import io.izzel.arclight.common.prts.kernel.sites.ThreadOrigin;
import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.arena.ArenaPassthrough;
import io.izzel.arclight.common.prts.kernel.diff.DiffLocator;
import io.izzel.arclight.common.prts.kernel.waitpoints.CoverageReport;
import io.izzel.arclight.common.prts.kernel.waitpoints.SiteInventory.WaitClass;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitLadder;
import io.izzel.arclight.common.prts.kernel.waitpoints.ForcedConvergence;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitPointRegistry;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitProgress;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitSite;
import io.izzel.arclight.common.prts.kernel.waitpoints.observe.WaitSiteReadings;
import io.izzel.arclight.common.prts.support.PrtsSeams;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/** Renders the full readout of the four pieces. The fields are observation requests: they are
 * published so an operator and the tests can see them, but they are not part of an approved
 * counter table. */
public final class KernelReadings {

    /** Internal two-view split of the readout sections; package-private and not a production key. */
    record DualExitView(java.util.Map<String, Object> controlView,
                        java.util.Map<String, Object> criteriaView) {
        boolean clean() {
            return controlView.keySet().stream().noneMatch(criteriaView::containsKey);
        }

        static DualExitView of(java.util.Map<String, Object> control,
                               java.util.Map<String, Object> criteria) {
            return new DualExitView(java.util.Map.copyOf(control), java.util.Map.copyOf(criteria));
        }

        static DualExitView empty() {
            return of(java.util.Map.of(), java.util.Map.of());
        }
    }

    static DualExitView dualExitView(java.util.Map<String, Object> control,
                                     java.util.Map<String, Object> criteria) {
        return DualExitView.of(control, criteria);
    }

    /** Composes the two fixed sections from the exported readings of the kernel instance. */
    static DualExitView dualExitView() {
        return dualExitView(io.izzel.arclight.common.prts.kernel.KernelModule.instance());
    }

    static DualExitView dualExitView(io.izzel.arclight.common.prts.kernel.KernelModule module) {
        java.util.Map<String, Object> control = new java.util.LinkedHashMap<>();
        java.util.Map<String, Object> criteria = new java.util.LinkedHashMap<>();
        if (module == null) {
            return DualExitView.empty();
        }
        for (String line : export(module)) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq);
            String value = line.substring(eq + 1);
            if (key.startsWith("plan.") || key.startsWith("budget.") || key.startsWith("degrade.")
                || key.startsWith("self.") || key.startsWith("kernel.")) {
                control.put(key, value);
            } else if (key.startsWith("wait.") || key.startsWith("world.") || key.startsWith("entity.")
                || key.startsWith("ai.") || key.startsWith("event.") || key.startsWith("chunk.")
                || key.startsWith("commit.") || key.startsWith("arena.")) {
                criteria.put(key, value);
            }
        }
        return DualExitView.of(control, criteria);
    }


    private KernelReadings() {
    }

    /** Renders the full export. */
    public static List<String> export(KernelModule module) {
        List<String> lines = new ArrayList<>();
        settings(lines, module);
        writeRights(lines, module);
        writePaths(lines, module);
        intentQueue(lines, module);
        tokens(lines, module);
        arena(lines, module);
        rejectCodes(lines, module);
        shareBudget(lines, module);
        eventOrderFace(lines);
        budgetStates(lines, module);
        degradation(lines, module);
        selfTimers(lines, module);
        domainReadings(lines, module);
        queryReadings(lines);
        scaleReadings(lines);
        readReadings(lines);
        quotaReadings(lines);
        healthReadings(lines);
        waitPoints(lines, module);
        waitLadderReadings(lines, module);
        differential(lines, module);
        contractLayers(lines, module);
        safety(lines, module);
        exits(lines, module);
        pipelineRows(lines, module);
        pipelineJobs(lines, module);
        nativeReadings(lines, module);
        pipelineClaims(lines, module);
        pipelineRights(lines, module);
        tickDigest(lines, module);
        arrivalDigest(lines, module);
        loadObservation(lines, module);
        stallAttribution(lines, module);
        chunkDemand(lines, module);
        regions(lines, module);
        worldReadouts(lines, module);
        control(lines, module);
        return lines;
    }

    /** The two ACC-09 counters: real neighbour-query calls and the current snapshot row count. The
     * snapshot value is replaced every tick and is never derived from the cumulative census. */
    private static void queryReadings(List<String> lines) {
        add(lines, "query.calls", EntityQueryReadings.queryCalls());
        add(lines, "entity.count", EntityQueryReadings.entityCount());
    }

    /** The read-only scale window: the entity count over the declared budget and the real entity
     * merges the scale trigger itself caused in that window. It does not change scheduling. */
    private static void scaleReadings(List<String> lines) {
        add(lines, "scale.entity_count", EntityQueryReadings.entityCount());
        add(lines, "scale.over_budget", ScaleBudgetReadings.overBudgetTicks());
        add(lines, "scale.degraded", ScaleBudgetReadings.degradedCount());
    }

    /** The formal materialized-unloaded count; absent until a complete managed window closes. */
    private static void readReadings(List<String> lines) {
        MaterializedUnloadedReadings.publishedValue().ifPresent(value ->
            add(lines, "read.materialized_unloaded", value));
    }

    /** The per-family quota over counters; only an over count is published, never the occupancy. */
    private static void quotaReadings(List<String> lines) {
        add(lines, "quota.machine_over", QuotaMachineWindow.overCount());
        add(lines, "quota.entity_over", QuotaEntityWindow.overCount());
        add(lines, "quota.net_over", QuotaNetWindow.overCount());
        add(lines, "quota.device_over", DeviceTickDeferral.overCount());
    }

    /** The four long-window slopes; all or none, and nothing before the warm-up window ends. */
    private static void healthReadings(List<String> lines) {
        if (!HealthReadings.published()) {
            return;
        }
        add(lines, "health.entity_slope", HealthReadings.entitySlope());
        add(lines, "health.churn_slope", HealthReadings.churnSlope());
        add(lines, "health.inflight_slope", HealthReadings.inflightSlope());
        add(lines, "health.alloc_slope", HealthReadings.allocSlope());
    }

    /** The three keys this group adds, and the whole of what it adds: no other product key is
     * written here, and a state that needs a refusal is a named state of the payload instead of a
     * new refusal code. */
    static final String OWNER_THREAD_BOUND_ID = "product.commit.owner_thread_bound_id";
    static final String DECLARATION_SEATS = "product.commit.declaration_seats";
    static final String RUN_IDENTITY = "product.commit.run_identity";

    /** The copy threshold the size gate is read against and the three limits of the seat dump. The
     * numbers are the plan's own and changing one of them is a reviewed change. */
    static final int SEAT_ROW_LIMIT = 64;
    static final int SEAT_COPY_THRESHOLD = 64;
    static final int SEAT_DUMP_BYTES = 8192;
    static final int SEAT_FIELD_BYTES = 512;

    static final String REQUESTED_CURRENT = "CURRENT";
    static final long REQUESTED_PLAN = -1L;
    static final String COLLECTED = "PROVEN";
    static final String UNPROVEN = "UNPROVEN";
    static final String INCONSISTENT = "INCONSISTENT";
    static final String SEAL_REFUSED = "REFUSED";
    static final String NO_DECLARATIONS = "NO_DECLARATIONS";
    static final String PAIRED = "PAIRED";
    static final String EPOCH_DRIFT = "EPOCH_DRIFT";
    static final String UNTRACKED = "UNTRACKED";
    static final String UNLIVE = "UNLIVE";
    static final String NOT_SEALED = "NOT_SEALED";
    static final String NOT_COMPARABLE = "NOT_COMPARABLE";
    static final String STAMP_NOT_WRITTEN = "NOT_WRITTEN";
    static final String END_MARKER = "end";

    public static List<String> forensicReadings(KernelModule module) {
        return KernelForensicReadings.forensicReadings(module);
    }

    static void seatDump(List<String> lines, FrozenDeclarations declarations, WorldEpochs epochs,
                         String state, String context) {
        KernelForensicReadings.seatDump(lines, declarations, epochs, state, context);
    }


    private static void settings(List<String> lines, KernelModule module) {
        add(lines, "kernel.category_enabled", KernelSettings.enabled());
        add(lines, "kernel.enforce_unregistered_writes", KernelSettings.enforceUnregisteredWrites());
        add(lines, "kernel.self_timers", KernelSettings.selfTimers());
        add(lines, "kernel.share_table", KernelSettings.shareTable());
        add(lines, "kernel.wait_registry", KernelSettings.waitRegistry());
        add(lines, "kernel.write_path_guard", KernelSettings.writePathGuard());
        add(lines, "kernel.commit_intents", KernelSettings.commitIntents());
        add(lines, "kernel.route_unregistered_writes", KernelSettings.routeUnregisteredWrites());
        add(lines, "kernel.degrade_actions", KernelSettings.degradeActions());
        add(lines, "kernel.degrade_rollback_ticks", KernelSettings.degradeRollbackTicks());
        add(lines, "kernel.intent_commit_mode", module.commitSegment().mode());
        add(lines, "kernel.write_path_tap_installed",
            io.izzel.arclight.common.prts.support.PrtsWorldWriteTaps.installed() ? 1 : 0);
        add(lines, "kernel.observation_requests", 1);
        add(lines, "kernel.e_budget_ms", format(KernelSettings.eBudgetMs()));
        add(lines, "kernel.world_share_ms", format(KernelSettings.worldShareMs()));
        add(lines, "kernel.reserve_ms", format(KernelSettings.reserveMs()));
        add(lines, "kernel.host_overhead_ms", format(KernelSettings.hostOverheadMs()));
        add(lines, "kernel.intent_queue_cap", KernelSettings.intentQueueCap());
        add(lines, "kernel.commit_budget", KernelSettings.commitBudget());
        add(lines, "kernel.commit_budget_max", KernelSettings.COMMIT_BUDGET_MAX);
        add(lines, "kernel.wait_bound_ms", KernelSettings.waitBoundMs());
        add(lines, "kernel.retry_budget", KernelSettings.retryBudget());
        add(lines, "kernel.self_window_ticks", KernelSettings.selfWindowTicks());
        add(lines, "kernel.self_warmup_ticks", KernelSettings.selfWarmupTicks());
        add(lines, "kernel.tick_index", module.tickIndex());
        seams(lines);
    }

    private static void seams(List<String> lines) {
        List<PrtsSeams.SeamState> states = PrtsSeams.states(KernelSettings::categoryEnabled);
        int reachable = 0;
        int applied = 0;
        List<String> gaps = new ArrayList<>();
        List<String> gapCategories = new ArrayList<>();
        for (PrtsSeams.SeamState state : states) {
            String prefix = "kernel.seam." + state.seam().seamId() + ".";
            add(lines, prefix + "category", state.seam().category());
            add(lines, prefix + "category_enabled", state.categoryEnabled() ? 1 : 0);
            add(lines, prefix + "decided", state.decisionKnown() ? (state.decidedToApply() ? 1 : 0) : -1);
            add(lines, prefix + "applied", state.applied() ? 1 : 0);
            add(lines, prefix + "reachable", state.reachable() ? 1 : 0);
            if (state.reachable()) {
                reachable++;
            } else {
                gaps.add(state.seam().seamId());
                if (!gapCategories.contains(state.seam().category())) {
                    gapCategories.add(state.seam().category());
                }
            }
            if (state.applied()) {
                applied++;
            }
        }
        add(lines, "kernel.seam_declared", states.size());
        add(lines, "kernel.seam_reachable", reachable);
        add(lines, "kernel.seam_applied", applied);
        add(lines, "kernel.seam_gap", gaps.size());
        add(lines, "kernel.seam_gap_list", join(gaps));
        add(lines, "kernel.seam_gap_categories", join(gapCategories));
        add(lines, "kernel.judgeable", KernelSettings.enabled() && gaps.isEmpty() ? 1 : 0);
    }

    private static void writeRights(List<String> lines, KernelModule module) {
        WriteLedger ledger = module.ledger();
        add(lines, "write.attempt_total", ledger.totalAttempts());
        add(lines, "write.granted_total", ledger.totalGranted());
        add(lines, "write.intent_total", ledger.totalIntent());
        add(lines, "write.denied_total", ledger.totalDenied());
        add(lines, "write.read_grant", ledger.readGrants());
        add(lines, "write.unregistered_attempt", ledger.unregisteredAttempts());
        add(lines, "write.unregistered_grant", ledger.unregisteredGrants());
        add(lines, "write.accounting_ok", ledger.accountingOk() ? 1 : 0);
        add(lines, "write.accounting_checked", ledger.checkedPairs());
        add(lines, "write.accounting_failures", ledger.accountingFailures());
        add(lines, "write.accounting_in_flight", ledger.inFlightAttempts());
        add(lines, "write.closure_pairs", ledger.pairCount());
        add(lines, "site.registry_entries", ledger.pairCount());
        add(lines, "site.registry_growth", 0);
        for (Map.Entry<String, WriteLedger.Pair> entry : ledger.pairs().entrySet()) {
            String key = safe(entry.getKey());
            WriteLedger.Pair pair = entry.getValue();
            add(lines, "write.by_world_site." + key + ".attempt", pair.attempts());
            add(lines, "write.by_world_site." + key + ".granted", pair.granted());
            add(lines, "write.by_world_site." + key + ".intent", pair.intent());
            add(lines, "write.by_world_site." + key + ".denied", pair.denied());
        }
        add(lines, "degrade.entered_by_unregistered", 0);
        add(lines, "degrade.would_degrade_total", module.shares().records().size());
        add(lines, "degrade.action_executed", module.shares().anyActionExecuted() ? 1 : 0);
    }

    private static void writePaths(List<String> lines, KernelModule module) {
        WorldWriteGuard guard = module.guard();
        WritePathCounters counters = guard.counters();
        add(lines, "write.path_guard_active", guard.active() ? 1 : 0);
        add(lines, "write.path_enforce", guard.enforcing() ? 1 : 0);
        add(lines, "write.path_routing", guard.routing() ? 1 : 0);
        add(lines, "write.path_attempt_total", counters.totalAttempts());
        add(lines, "write.path_granted_total", counters.total(WriteDisposition.GRANT));
        add(lines, "write.path_intent_total", counters.total(WriteDisposition.INTENT));
        add(lines, "write.path_denied_total", counters.total(WriteDisposition.DENY));
        add(lines, "write.path_unregistered_attempt", counters.unregisteredAttempts());
        add(lines, "write.path_accounting_ok", counters.closureHolds() ? 1 : 0);
        add(lines, "write.path_pairs_checked", counters.pairsChecked());
        add(lines, "write.undeclared_threads", guard.undeclaredThreads());
        add(lines, "write.declared_holders", guard.declaredHolders());
        for (WritePath path : WritePath.values()) {
            add(lines, "write.path." + path.key() + ".attempts", counters.attemptsAt(path));
            for (ThreadOrigin origin : ThreadOrigin.values()) {
                for (HolderKind holder : HolderKind.values()) {
                    String prefix = "write.path." + path.key() + "." + origin.key() + "."
                        + holder.name().toLowerCase(Locale.ROOT) + ".";
                    add(lines, prefix + "attempts", counters.attempts(path, origin, holder));
                    for (WriteDisposition disposition : WriteDisposition.values()) {
                        add(lines, prefix + disposition.name().toLowerCase(Locale.ROOT),
                            counters.count(path, origin, holder, disposition));
                    }
                }
            }
        }
        WriteDecision last = guard.lastDecision();
        add(lines, "write.last_decision.present", last == null ? 0 : 1);
        add(lines, "write.last_decision.path", last == null ? "none" : last.path().key());
        add(lines, "write.last_decision.origin", last == null ? "none" : last.origin().key());
        add(lines, "write.last_decision.holder", last == null ? "none"
            : last.holder().name().toLowerCase(Locale.ROOT));
        add(lines, "write.last_decision.disposition", last == null ? "none"
            : last.disposition().name().toLowerCase(Locale.ROOT));
        add(lines, "write.last_decision.code", last == null || last.code() == null ? "none"
            : last.code().text());
        add(lines, "write.last_decision.site", last == null ? "none" : last.siteId());
        add(lines, "write.last_decision.thread", last == null ? "none" : last.threadRef());
        add(lines, "write.last_decision.world", last == null ? "none" : last.worldId());
        add(lines, "write.last_decision.tick", last == null ? 0L : last.tickIndex());
        add(lines, "write.payload_applied", guard.payloads().appliedCount());
        add(lines, "write.payload_failed", guard.payloads().failedCount());
        add(lines, "write.payload_threw", guard.payloads().threwCount());
        add(lines, "write.payload_unbound", guard.payloads().unboundCount());
        add(lines, "write.payload_dropped", guard.payloads().droppedCount());
        add(lines, "write.payload_abandoned", guard.payloads().abandonedCount());
        add(lines, "write.payload_pending", guard.payloads().pendingCount());
        add(lines, "write.payload_world_stale", guard.staleWorldRefusals());
        add(lines, "write.commit_foreign_thread", guard.foreignCommits());
        add(lines, "write.world_epochs_tracked", guard.worldEpochs().tracking() ? 1 : 0);
        add(lines, "write.world_epochs_live", guard.worldEpochs().liveWorlds());
        add(lines, "write.world_epochs_changes", guard.worldEpochs().epochChanges());
        WriteVersionSlots versions = module.versionSlots();
        add(lines, "write.version_slots.enabled", versions.enabled() ? 1 : 0);
        add(lines, "write.version_slots.active", versions.activeSlots());
        add(lines, "write.version_slots.granted", versions.grantedCount());
        add(lines, "write.version_slots.advanced", versions.advancedCount());
        add(lines, "write.version_slots.world_drops", versions.worldDropCount());
        add(lines, "write.version_slots.reclaimed", versions.reclaimedCount());
        add(lines, "write.version_slots.carried", versions.carriedCount());
        add(lines, "write.version_slots.not_carried", versions.notCarriedCount());
        add(lines, "write.path_accounting_in_flight", counters.inFlightAttempts());
        controlledSlots(lines, module);
    }

    /** The claim face of the controlled write channel. The three verdicts are published next to the
     * landing face they must not be confused with: a captured write is a claim the decision point
     * took, not a write that landed, so captured, landed and the commit entries stay three fields. */
    private static void controlledSlots(List<String> lines, KernelModule module) {
        WriteControlledSlots slots = module.controlledSlots();
        add(lines, "write.controlled.enabled", slots.enabled() ? 1 : 0);
        add(lines, "write.controlled.slots", slots.slots());
        add(lines, "write.controlled.registered", slots.registeredCount());
        add(lines, "write.controlled.renewed", slots.renewedCount());
        add(lines, "write.controlled.advanced", slots.advancedCount());
        add(lines, "write.controlled.refused", slots.refusedCount());
        add(lines, "write.controlled.refused.wildcard",
            slots.refusedCount(WriteControlledSlots.Refusal.WILDCARD_KEY));
        add(lines, "write.controlled.refused.empty_key",
            slots.refusedCount(WriteControlledSlots.Refusal.EMPTY_KEY));
        add(lines, "write.controlled.refused.empty_write_set",
            slots.refusedCount(WriteControlledSlots.Refusal.EMPTY_WRITE_SET));
        add(lines, "write.controlled.refused.plan_sequence",
            slots.refusedCount(WriteControlledSlots.Refusal.PLAN_SEQUENCE_INVALID));
        add(lines, "write.controlled.refused.duplicate",
            slots.refusedCount(WriteControlledSlots.Refusal.DUPLICATE_KEY));
        add(lines, "write.controlled.attempts", slots.attemptsCount());
        add(lines, "write.controlled.default_path", slots.defaultPathCount());
        add(lines, "write.controlled.captured", slots.capturedCount());
        add(lines, "write.controlled.rejected", slots.rejectedCount());
        add(lines, "write.controlled.not_executable", slots.notExecutableCount());
        add(lines, "write.controlled.conservation_ok", slots.conservationHolds() ? 1 : 0);
        add(lines, "write.controlled.landed", module.commits().sequence());
        WriteControlledSlots.Decision decision = slots.lastDecision();
        add(lines, "write.controlled.last.verdict", decision == null ? "none"
            : decision.verdict().name().toLowerCase(Locale.ROOT));
        add(lines, "write.controlled.last.reason", decision == null ? "none" : decision.reason());
        add(lines, "write.controlled.last.world", decision == null || decision.key() == null ? "none"
            : decision.key().worldId());
        add(lines, "write.controlled.last.domain",
            decision == null || decision.key() == null ? "none" : decision.key().domainId());
        add(lines, "write.controlled.last.level", decision == null || decision.key() == null ? "none"
            : decision.key().level().name().toLowerCase(Locale.ROOT));
        add(lines, "write.controlled.last.segment",
            decision == null || decision.key() == null ? "none" : decision.key().segment());
        add(lines, "write.controlled.last.plan_sequence", decision == null ? 0L
            : decision.planSequence());
        add(lines, "write.controlled.last.node_key", decision == null ? "none"
            : decision.planNodeKey());
        add(lines, "write.controlled.last.position", decision == null ? -1 : decision.position());
        add(lines, "write.controlled.last.write_set_digest", decision == null ? "none"
            : decision.writeSetDigest());
        add(lines, "write.controlled.last.space_digest", decision == null ? "none"
            : decision.spaceDigest());
        add(lines, "write.controlled.last.covering", decision == null ? 0 : decision.covering());
        WriteControlledSlots.WriteRefusal refusal = slots.lastRefusal();
        add(lines, "write.controlled.last_refusal.reason", refusal == null ? "none"
            : refusal.reason());
        add(lines, "write.controlled.last_refusal.site", refusal == null ? "none" : refusal.siteId());
        add(lines, "write.controlled.last_refusal.holder", refusal == null ? "none"
            : refusal.holderKind().name().toLowerCase(Locale.ROOT));
        add(lines, "write.controlled.last_refusal.world", refusal == null ? "none"
            : refusal.worldId());
        add(lines, "write.controlled.last_refusal.domain", refusal == null ? "none"
            : refusal.domainId());
        add(lines, "write.controlled.last_refusal.level", refusal == null ? "none"
            : refusal.level().name().toLowerCase(Locale.ROOT));
        add(lines, "write.controlled.last_refusal.segment", refusal == null ? "none"
            : refusal.segment());
        add(lines, "write.controlled.last_refusal.plan_sequence", refusal == null ? 0L
            : refusal.planSequence());
        add(lines, "write.controlled.last_refusal.node_key", refusal == null ? "none"
            : refusal.planNodeKey());
        add(lines, "write.controlled.last_refusal.tick", refusal == null ? 0L : refusal.tickIndex());
        add(lines, "write.controlled.last_refusal.expected_version", refusal == null ? 0L
            : refusal.expectedVersion());
        add(lines, "write.controlled.last_refusal.carried_version", refusal == null ? 0L
            : refusal.carriedVersion());
        add(lines, "write.controlled.last_refusal.world_epoch", refusal == null ? 0L
            : refusal.worldEpoch());
        add(lines, "write.controlled.last_refusal.slot_generation", refusal == null ? 0L
            : refusal.slotGeneration());
        add(lines, "write.controlled.last_refusal.write_set_digest", refusal == null ? "none"
            : refusal.writeSetDigest());
        add(lines, "write.controlled.last_refusal.space_digest", refusal == null ? "none"
            : refusal.spaceDigest());
        add(lines, "write.controlled.last_refusal.covering", refusal == null ? 0
            : refusal.covering());
    }

    private static void intentQueue(List<String> lines, KernelModule module) {
        IntentQueue intents = module.intents();
        CommitSegment segment = module.commitSegment();
        add(lines, "intent.queue_depth", intents.depth());
        add(lines, "intent.queue_cap", intents.capacity());
        add(lines, "intent.queue_slope", intents.depthSlope());
        add(lines, "intent.enqueued", intents.enqueuedCount());
        add(lines, "intent.committed", intents.committedCount());
        add(lines, "intent.rejected_full", intents.rejectedFullCount());
        add(lines, "intent.order_violations", intents.orderViolationCount());
        add(lines, "intent.executed", intents.executedCount());
        add(lines, "intent.payload_refusals", intents.payloadRefusalCount());
        add(lines, "intent.last_exec_tick", intents.lastExecTick());
        add(lines, "intent.commit_mode", segment.mode());
        add(lines, "intent.commit_passes", segment.passes());
        add(lines, "intent.commit_steps", segment.steps());
        add(lines, "intent.commit_ms", format(segment.walkNanos() / 1_000_000.0));
        add(lines, "intent.commit_cursor", segment.cursor());
        add(lines, "intent.commit_refusals", segment.refusals());
        add(lines, "intent.released", intents.releasedCount());
        add(lines, "intent.retry_exhausted", intents.retryExhaustedCount());
        add(lines, "intent.retry_budget", intents.retryBudget());
        add(lines, "intent.shards", intents.shardCount());
        add(lines, "intent.commit_released", segment.released());
        add(lines, "intent.commit_foreign_thread", segment.foreignRuns());
        add(lines, "intent.commit_owner_bound", segment.ownerBound() ? 1 : 0);
        add(lines, "intent.commit_owner_conflicts", segment.ownerConflicts());
        add(lines, "intent.commit_budget", segment.lastBudget());
        add(lines, "intent.commit_budget_stops", segment.budgetStops());
        add(lines, "intent.commit_last_steps", segment.lastSteps());
        add(lines, "intent.commit_last_pending", segment.lastPending());
        add(lines, "intent.commit_last_truncated", segment.lastTruncated() ? 1 : 0);
        for (String world : intents.worlds()) {
            String prefix = "intent.world." + safe(world) + ".";
            add(lines, prefix + "depth", intents.depth(world));
            add(lines, prefix + "cursor", segment.cursor(world));
        }
    }

    private static void tokens(List<String> lines, KernelModule module) {
        OwnerRegistry owners = module.owners();
        OwnerGrantPoint grants = module.ownerGrants();
        add(lines, "token.active", owners.activeTokens());
        add(lines, "token.acquire_calls", owners.acquireCalls());
        add(lines, "token.release_calls", owners.releaseCalls());
        add(lines, "token.acquired", owners.acquiredCount());
        add(lines, "token.reacquired", owners.reacquiredCount());
        add(lines, "token.released", owners.releasedCount());
        add(lines, "token.release_refused", owners.releaseRefusedCount());
        add(lines, "token.expired_reclaimed", owners.expiredReclaimedCount());
        add(lines, "token.double_holder", owners.doubleHolderCount());
        add(lines, "token.reclaim_passes", owners.reclaimPasses());
        add(lines, "token.conservation_ok", owners.conservationHolds() ? 1 : 0);
        add(lines, "token.grants_enabled", grants.enabled() ? 1 : 0);
        add(lines, "token.declared", grants.declaredCount());
        add(lines, "token.granted", grants.grantedCount());
        add(lines, "token.released_by_plan", grants.releasedByPlanCount());
        add(lines, "token.held_by_declarations", grants.heldCount());
        add(lines, "token.refused", grants.refusedCount());
        add(lines, "token.refused.cross_world", grants.refusedCrossWorldCount());
        add(lines, "token.refused.expired", grants.refusedExpiredCount());
        add(lines, "token.refused.no_version", grants.refusedNoVersionCount());
        add(lines, "token.refused.double_holder", grants.refusedDoubleHolderCount());
        add(lines, "token.refused.undeclared", grants.refusedUndeclaredCount());
        RejectTrigger.Diag5 refusal = grants.lastRefusal();
        add(lines, "token.last_refusal.code", refusal == null ? "none" : refusal.code());
        add(lines, "token.last_refusal.trigger", grants.lastRefusalTrigger() == null ? "none"
            : grants.lastRefusalTrigger().name());
        add(lines, "token.last_refusal.site", refusal == null ? "none" : refusal.siteId());
        add(lines, "token.last_refusal.thread", refusal == null ? "none" : refusal.threadRef());
        add(lines, "token.last_refusal.world", refusal == null ? "none" : refusal.worldId());
        add(lines, "token.last_refusal.tick", refusal == null ? 0L : refusal.tickIndex());
        add(lines, "token.last_refusal.domain", grants.lastRefusedDomain().isEmpty() ? "none"
            : grants.lastRefusedDomain());
    }

    /** The arena face: the pin and release pairs of the slots, and the two reserved shapes that
     * carry what the model does not name. Every field is an observation request; no gate reads one. */
    private static void arena(List<String> lines, KernelModule module) {
        ArenaLedger ledger = module.arena();
        ArenaPassthrough passthrough = module.passthrough();
        ArenaPassthrough.Reading reading = passthrough.reading();
        add(lines, "arena.observation_only", 1);
        add(lines, "arena.claims", ledger.claims());
        add(lines, "arena.releases", ledger.releases());
        add(lines, "arena.pinned", ledger.pinnedCount());
        add(lines, "arena.generation_bumps", ledger.generationBumps());
        add(lines, "arena.foreign_writes", ledger.foreignWrites());
        add(lines, "arena.refusals", ledger.refusals());
        add(lines, "arena.stale_releases", ledger.staleReleases());
        add(lines, "arena.repeat_releases", ledger.repeatReleases());
        add(lines, "arena.quarantined_slots", ledger.quarantinedSlots());
        add(lines, "arena.pin_pairs_hold", ledger.pinPairsHold() ? 1 : 0);
        add(lines, "arena.slots", reading.slots());
        add(lines, "arena.slots_held", reading.held());
        add(lines, "arena.passthrough_written", reading.written());
        add(lines, "arena.passthrough_read", reading.read());
        add(lines, "arena.passthrough_lost", reading.lost());
        add(lines, "arena.roundtrip_pairs", reading.roundtripPairs());
        add(lines, "arena.roundtrip_equal", reading.roundtripEqual());
        add(lines, "arena.roundtrip_diff", reading.roundtripDiff());
        add(lines, "arena.version_checks", reading.versionChecks());
        add(lines, "arena.version_publishes", reading.versionPublishes());
        add(lines, "arena.version_mismatch", reading.versionMismatch());
        add(lines, "arena.bytes_kept", reading.bytesKept());
    }

    /** The differential of the two arms: how many tick pairs were compared and how many agreed, the
     * first fork down to one row and one field, and what the comparison could not place. Every field
     * is an observation request; no gate reads one. */
    private static void differential(List<String> lines, KernelModule module) {
        DiffLocator.DiffReport report = module.arms().report();
        add(lines, "diff.observation_only", 1);
        add(lines, "diff.arms", 2);
        add(lines, "diff.tick_pairs", report.tickPairs());
        add(lines, "diff.equal", report.equal());
        add(lines, "diff.rate", format(report.rate()));
        add(lines, "diff.algorithm", report.algorithmId().isEmpty() ? "none" : report.algorithmId());
        add(lines, "diff.unattributed", report.unattributed());
        add(lines, "diff.first_fork_tick", report.firstForkTick());
        add(lines, "diff.first_fork_world", report.firstForkWorld().isEmpty() ? "none"
            : safe(report.firstForkWorld()));
        add(lines, "diff.first_fork_region", report.firstForkRegion().isEmpty() ? "none"
            : safe(report.firstForkRegion()));
        add(lines, "diff.first_fork_batch", report.firstForkBatch());
        add(lines, "diff.first_fork_entity", report.firstForkEntityId());
        add(lines, "diff.first_fork_host_ordinal", report.firstForkHostOrdinal());
        add(lines, "diff.first_fork_field", report.firstForkField().isEmpty() ? "none"
            : report.firstForkField());
        add(lines, "diff.forked_fields", report.fieldCount());
        add(lines, "diff.attributed_sites", report.attributedSites());
        add(lines, "diff.located_rows", report.locatedRows());
    }

    /** The three rungs of the wait ladder: the four items each carries, the three counters whose
     * sum is the reached and effective total, and the return gate that needs a clean run and the
     * progress signal moving again. Every field is an observation request; no gate reads one. */
    private static void waitLadderReadings(List<String> lines, KernelModule module) {
        WaitLadder ladder = module.waitLadder();
        WaitLadder.Sign sign = ladder.sign();
        add(lines, "wait.ladder.observation_only", 1);
        add(lines, "wait.ladder.levels", ladder.rungs().size());
        add(lines, "wait.ladder.actions_enabled", sign.actionsEnabled() ? 1 : 0);
        add(lines, "wait.ladder.rollback_ticks", KernelSettings.waitRollbackTicks());
        add(lines, "wait.ladder.deepest", sign.deepest().name().toLowerCase(Locale.ROOT));
        add(lines, "wait.ladder.entered_tick", sign.enteredTick());
        add(lines, "wait.ladder.ticks_observed", sign.ticksObserved());
        add(lines, "wait.ladder.ticks_clean", sign.cleanTicks());
        add(lines, "wait.ladder.skipped_total", sign.skippedCount());
        add(lines, "wait.ladder.entered_total", ladder.enteredTotal());
        add(lines, "wait.ladder.effective_total", ladder.effectiveTotal());
        add(lines, "wait.ladder.returned_total", ladder.returnedTotal());
        for (WaitLadder.Rung rung : ladder.rungs()) {
            String prefix = "wait.ladder.row." + rung.level().name().toLowerCase(Locale.ROOT) + ".";
            add(lines, prefix + "code", rung.code().text());
            add(lines, prefix + "trigger", rung.trigger());
            add(lines, prefix + "action", rung.action());
            add(lines, prefix + "signal", rung.signal());
            add(lines, prefix + "return", rung.returnCondition());
        }
        for (WaitLadder.Counters counters : ladder.counters()) {
            String prefix = "wait.ladder.row." + counters.level().name().toLowerCase(Locale.ROOT)
                + ".";
            add(lines, prefix + "entered", counters.entered());
            add(lines, prefix + "effective", counters.effective());
            add(lines, prefix + "returned", counters.returned());
            add(lines, prefix + "in_force", counters.level() == sign.deepest() ? 1 : 0);
        }
        for (WaitLadder.Rung rung : ladder.rungs()) {
            WaitLadder.Gate gate = ladder.gate(rung.level(), KernelSettings.waitRollbackTicks());
            String prefix = "wait.gate." + rung.level().name().toLowerCase(Locale.ROOT) + ".";
            add(lines, prefix + "window_ticks", gate.windowTicks());
            add(lines, prefix + "clean_ticks", gate.cleanTicks());
            add(lines, prefix + "second_bound", gate.secondBound() ? 1 : 0);
            add(lines, prefix + "second_source", gate.secondSource());
            add(lines, prefix + "second_satisfied", gate.secondSatisfied() ? 1 : 0);
            add(lines, prefix + "ready", gate.ready() ? 1 : 0);
            add(lines, prefix + "blocked_by", gate.blockedBy());
        }
    }

    /** One aggregate pair derived from the live child settlements. */
    record WorldResChildShares(double genShareMs, double lightShareMs) {
    }

    /** Selects the latest current-epoch settlement per world and aggregates only SETTLED child
     * shares. It returns null when no live settlement covers the source; it never synthesizes a
     * zero for an unobserved, over-parent or unknown child. */
    static WorldResChildShares worldResChildShares(List<WorldResChildBudget> settlements,
                                                    ToLongFunction<String> epochOf) {
        if (settlements == null || settlements.isEmpty() || epochOf == null) {
            return null;
        }
        Map<String, WorldResChildBudget> latest = new HashMap<>();
        for (WorldResChildBudget budget : settlements) {
            if (budget == null || budget.worldId() == null) {
                continue;
            }
            long currentEpoch;
            try {
                currentEpoch = epochOf.applyAsLong(budget.worldId());
            } catch (Throwable unreadable) {
                continue;
            }
            if (budget.epoch() != currentEpoch) {
                continue;
            }
            WorldResChildBudget previous = latest.get(budget.worldId());
            if (previous == null || budget.tickIndex() > previous.tickIndex()) {
                latest.put(budget.worldId(), budget);
            }
        }
        double gen = 0.0;
        double light = 0.0;
        boolean covered = false;
        for (WorldResChildBudget budget : latest.values()) {
            if (budget.status() != WorldResChildBudget.Status.SETTLED) {
                continue;
            }
            double nextGen = gen + budget.genShareMs();
            double nextLight = light + budget.lightShareMs();
            if (!Double.isFinite(nextGen) || !Double.isFinite(nextLight)) {
                return null;
            }
            gen = nextGen;
            light = nextLight;
            covered = true;
        }
        return covered ? new WorldResChildShares(gen, light) : null;
    }

    static void worldresChildSignals(List<String> lines, List<WorldResChildBudget> settlements,
                                     ToLongFunction<String> epochOf) {
        WorldResChildShares shares = worldResChildShares(settlements, epochOf);
        if (shares == null) {
            return;
        }
        add(lines, "budget.worldres.gen_share_ms", format(shares.genShareMs()));
        add(lines, "budget.worldres.light_share_ms", format(shares.lightShareMs()));
    }

    private static void rejectCodes(List<String> lines, KernelModule module) {
        for (RejectCode code : RejectCode.values()) {
            add(lines, "reject." + code.text(), module.ledger().codeCount(code));
        }
        add(lines, "reject.trigger_rows", RejectTrigger.values().length);
        add(lines, "reject.new_codes", 0);
    }

    /** The two formal event rows appear only after a complete observed RCON root, so a missing
     * line means the source was not covered rather than a measured zero. */
    private static void eventOrderFace(List<String> lines) {
        BukkitEventOrderObserver.reading().ifPresent(reading -> {
            add(lines, "event.order_violation", reading.orderViolation());
            add(lines, "event.nesting_depth", reading.nestingDepth());
        });
    }

    private static void shareBudget(List<String> lines, KernelModule module) {
        SharePlanner shares = module.shares();
        ShareTable table = shares.lastTable();
        ConservationCheck conservation = module.conservation();
        add(lines, "budget.share_rows",
            table == null ? 0 : ShareClass.ASSERTED.size());
        add(lines, "budget.dim_rows", 2);
        add(lines, "budget.overrun_dims", 2);
        add(lines, "budget.conservation_ok", conservation.ok() ? 1 : 0);
        add(lines, "budget.conservation_over_ms", format(conservation.overByMs()));
        add(lines, "budget.conservation_planned", conservation.planned() ? 1 : 0);
        add(lines, "budget.conservation_state", conservation.verdict().name().toLowerCase(Locale.ROOT));
        add(lines, "budget.conservation_item",
            conservation.item().isEmpty() ? "none" : conservation.item());
        add(lines, "budget.conservation_term_shares_ms", format(conservation.sumSharesMs()));
        add(lines, "budget.conservation_term_reserve_ms", format(conservation.reserveMs()));
        add(lines, "budget.conservation_term_host_ms", format(conservation.hostOverheadMs()));
        add(lines, "budget.conservation_planned_ms", format(conservation.plannedMs()));
        add(lines, "budget.conservation_slack_ms", format(conservation.slackMs()));
        add(lines, "budget.conservation_critical_slack_ms", format(conservation.eBudgetMs()
            * ConservationCheck.CRITICAL_SLACK_FRACTION));
        add(lines, "budget.conservation_reserve_borrowed", shares.reserveBorrowedCount());
        add(lines, "budget.e_budget_ms", format(KernelSettings.eBudgetMs()));
        add(lines, "budget.host_overhead_ms", format(KernelSettings.hostOverheadMs()));
        add(lines, "budget.sum_shares_ms", table == null ? "0.000" : format(table.sumSharesMs()));
        add(lines, "budget.sum_used_ms", table == null ? "0.000" : format(table.sumUsedMs()));
        if (table != null) {
            for (ShareClass shareClass : ShareClass.values()) {
                double share = 0.0;
                double used = 0.0;
                for (ShareTable.ShareRow row : table.rows()) {
                    if (row.shareClass() == shareClass) {
                        share += row.shareMs();
                        used += row.usedMs();
                    }
                }
                add(lines, "budget." + shareClass.key() + "_share_ms", format(share));
                add(lines, "budget." + shareClass.key() + "_used_ms", format(used));
                add(lines, "budget." + shareClass.key() + "_margin_ms", format(share - used));
            }
            for (String world : table.worlds()) {
                for (ShareTable.ShareRow row : table.rowsOf(world)) {
                    String prefix = "budget.by_world." + safe(world) + "." + row.shareClass().key();
                    add(lines, prefix + ".share_ms", format(row.shareMs()));
                    add(lines, prefix + ".used_ms", format(row.usedMs()));
                    add(lines, prefix + ".margin_ms", format(row.marginMs()));
                }
            }
        } else {
            for (ShareClass shareClass : ShareClass.values()) {
                add(lines, "budget." + shareClass.key() + "_share_ms", "0.000");
                add(lines, "budget." + shareClass.key() + "_used_ms", "0.000");
                add(lines, "budget." + shareClass.key() + "_margin_ms", "0.000");
            }
        }
        worldresChildSignals(lines, module.worldResChildSettlements(),
            module.guard().worldEpochs()::epochOf);
        add(lines, "budget.reserve_row", table == null ? 0 : 1);
        add(lines, "budget.reserve_ms", table == null ? format(KernelSettings.reserveMs())
            : format(table.reserve().reserveMs()));
        add(lines, "budget.reserve_used_ms", table == null ? "0.000"
            : format(table.reserve().usedMs()));
        add(lines, "budget.reserve_remaining_ms", table == null ? format(KernelSettings.reserveMs())
            : format(table.reserve().remainingMs()));
        add(lines, "budget.reserve_borrowed", shares.reserveBorrowedCount());
        add(lines, "budget.hunger_events", shares.hungerEventCount());
        add(lines, "budget.would_degrade_level", degradeLevel(shares));
        add(lines, "budget.action_executed", shares.anyActionExecuted() ? 1 : 0);
        add(lines, "budget.class_overrun_total", shares.classOverrunTotal());
        add(lines, "budget.world_overrun_total", shares.worldOverrunTotal());
        for (ShareClass shareClass : ShareClass.values()) {
            add(lines, "budget.over_class_" + shareClass.key(), shares.classOverrunCount(shareClass));
        }
        List<String> budgetWorlds = new ArrayList<>();
        if (table != null) {
            budgetWorlds.addAll(table.worlds());
        }
        for (String overrunWorld : shares.overrunWorlds()) {
            if (!budgetWorlds.contains(overrunWorld)) {
                budgetWorlds.add(overrunWorld);
            }
        }
        for (String world : budgetWorlds) {
            add(lines, "budget.over_world_" + safe(world), shares.worldOverrunCount(world));
        }
        metering(lines, module);
    }

    /** The per-class metering of one tick: one row per share class, zero values included, the timer
     * rows that fed it and the timer rows that feed no class. */
    private static void metering(List<String> lines, KernelModule module) {
        ShareMeter.TickReading metering = module.metering();
        add(lines, "budget.meter.enabled", metering != null && metering.timerEnabled() ? 1 : 0);
        add(lines, "budget.meter.classes", metering == null ? 0 : metering.rowCount());
        add(lines, "budget.meter.expected_classes", ShareClass.rowCount());
        add(lines, "budget.meter.complete", metering != null && metering.complete() ? 1 : 0);
        add(lines, "budget.meter.unmapped", metering == null ? "-" : selfKeys(metering.unmapped()));
        add(lines, "budget.meter.missing", metering == null ? "-" : classKeys(metering.missing()));
        for (ShareClass shareClass : ShareClass.values()) {
            ShareMeter.ClassReading row = metering == null ? null : metering.row(shareClass);
            add(lines, "budget.meter." + shareClass.key() + ".used_ms",
                row == null ? "0.000" : format(row.usedMs()));
            add(lines, "budget.meter." + shareClass.key() + ".sample_nanos",
                row == null ? 0L : row.sampleNanos());
            add(lines, "budget.meter." + shareClass.key() + ".sources",
                row == null ? "-" : selfKeys(row.sources()));
        }
    }

    /** The three contract layers of one tick: the frozen plan and its orders, the job layer that
     * follows them and the commit log that judges what was reached. Every field here is an
     * observation request; no gate, verdict or release reads one of them. */
    private static void contractLayers(List<String> lines, KernelModule module) {
        add(lines, "plan.observation_only", 1);
        add(lines, "plan.enabled", KernelSettings.tickPlan() ? 1 : 0);
        add(lines, "plan.wallclock_reads", module.planClock().reads());
        add(lines, "plan.job_graph_enabled", KernelSettings.jobGraph() ? 1 : 0);
        add(lines, "plan.commit_log_enabled", KernelSettings.commitLog() ? 1 : 0);
        TickPlanStore store = module.plans();
        TickPlan plan = store.latest();
        TickPlanStore.Control control = store.control();
        add(lines, "plan.plans_built", store.plansBuilt());
        add(lines, "plan.failures", store.failures());
        add(lines, "plan.failure_rate", format(store.failureRate()));
        add(lines, "plan.last_failure", store.lastFailure() == null ? "none"
            : store.lastFailure().text());
        add(lines, "plan.rebuilds", store.rebuilds());
        add(lines, "plan.bootstrap_skips", store.bootstrapSkips());
        add(lines, "plan.unknown_sites", store.unknownSites());
        add(lines, "plan.history", store.historySize() + "/" + store.historyCap());
        add(lines, "plan.unresolved_lookups", store.unresolvedLookups());
        add(lines, "plan.nanos_last", module.planNanosLast());
        add(lines, "plan.nanos_total", module.planNanosTotal());
        add(lines, "plan.nanos_max", module.planNanosMax());
        add(lines, "plan.nanos_builds", module.planNanosBuilds());
        add(lines, "plan.nanos_per_build", module.planNanosBuilds() == 0L ? 0L
            : module.planNanosTotal() / module.planNanosBuilds());
        // The chunk-pipeline declaration step is timed apart from the whole plan build: the chunk
        // pipeline domain itself executes it inside the freeze, not the shared planner.
        add(lines, "plan.c1.nanos_last", module.planC1NanosLast());
        add(lines, "plan.c1.nanos_total", module.planC1NanosTotal());
        add(lines, "plan.c1.nanos_max", module.planC1NanosMax());
        add(lines, "plan.c1.nanos_builds", module.planC1NanosBuilds());
        add(lines, "plan.c1.nanos_per_build", module.planC1NanosBuilds() == 0L ? 0L
            : module.planC1NanosTotal() / module.planC1NanosBuilds());
        // The one formal graph-recompute counter; omitted until a graph build covers the source.
        RecomputeUnbounded.reading().ifPresent(value ->
            add(lines, "recompute.unbounded", value));
        add(lines, "plan.control_observed", control.observed() ? 1 : 0);
        add(lines, "plan.control_tick", control.tickIndex());
        add(lines, "plan.control_sequence", control.planSequence());
        add(lines, "plan.control_world_generation", control.worldSetGeneration());
        add(lines, "plan.control_min_margin_ms", format(control.minMarginMs()));
        add(lines, "plan.control_overrun_hits", control.overrunHits());
        add(lines, "plan.control_wait_bound_hits", control.waitBoundHits());
        add(lines, "plan.control_reserve_remaining_ms", format(control.reserveRemainingMs()));
        add(lines, "plan.control_degrade_state", control.degradeState());
        TickPlanStore.Feedback feedback = store.feedback();
        add(lines, "plan.feedback_enabled", KernelSettings.planFeedback() ? 1 : 0);
        add(lines, "plan.feedback_taken", feedback.observed() ? 1 : 0);
        add(lines, "plan.feedback_scope", feedback.scope());
        add(lines, "plan.feedback_taken_tick", feedback.tickIndex());
        add(lines, "plan.feedback_taken_sequence", feedback.planSequence());
        add(lines, "plan.feedback_tick_failures", feedback.tickFailures());
        add(lines, "plan.feedback_tick_unknown_sites", feedback.tickUnknownSites());
        add(lines, "plan.feedback_total_failures", feedback.totalFailures());
        add(lines, "plan.feedback_total_unknown_sites", feedback.totalUnknownSites());
        add(lines, "plan.feedback_taken_failure_rate", format(feedback.failureRate()));
        TickPlanStore.Feedback consumed = plan == null ? TickPlanStore.Feedback.none()
            : plan.feedback();
        add(lines, "plan.consumed", consumed.observed() ? 1 : 0);
        add(lines, "plan.consumed_scope", consumed.scope());
        add(lines, "plan.consumed_tick", consumed.tickIndex());
        add(lines, "plan.consumed_sequence", consumed.planSequence());
        add(lines, "plan.consumed_failure_rate", format(consumed.failureRate()));
        add(lines, "plan.consumed_unknown_sites", consumed.totalUnknownSites());
        add(lines, "plan.consumed_tick_failures", consumed.tickFailures());
        add(lines, "plan.consumed_tick_unknown_sites", consumed.tickUnknownSites());
        long carried = plan == null || !consumed.observed() ? -1L
            : plan.tickIndex() - consumed.tickIndex();
        add(lines, "plan.feedback_carried_ticks", carried);
        add(lines, "plan.feedback_stale", carried > 1L ? 1 : 0);
        if (plan == null) {
            add(lines, "plan.tick", 0L);
            add(lines, "plan.sequence", 0L);
            add(lines, "plan.world_generation", 0L);
            add(lines, "plan.worlds", 0);
            add(lines, "plan.nodes", 0);
            add(lines, "plan.edges", 0);
            add(lines, "plan.affinity_groups", 0);
            add(lines, "plan.split_intents", 0);
            add(lines, "plan.unknown_sites_in_plan", 0);
            add(lines, "plan.topological_order", "-");
            add(lines, "plan.commit_order", "-");
            add(lines, "plan.commit_steps", 0);
            add(lines, "plan.modes", "-");
            add(lines, "plan.content_hash", 0L);
            add(lines, "plan.share_rows", 0);
        } else {
            add(lines, "plan.tick", plan.tickIndex());
            add(lines, "plan.sequence", plan.planSequence());
            add(lines, "plan.world_generation", plan.worldSetGeneration());
            add(lines, "plan.worlds", plan.worlds().size());
            add(lines, "plan.nodes", plan.graph().nodeCount());
            add(lines, "plan.edges", plan.graph().edgeCount());
            add(lines, "plan.affinity_groups", plan.graph().affinity().size());
            add(lines, "plan.split_intents", plan.splitIntents());
            add(lines, "plan.unknown_sites_in_plan", plan.unknownSites());
            add(lines, "plan.topological_order", KernelCommitReadings.joinIds(plan.topologicalOrder()));
            add(lines, "plan.commit_order", KernelCommitReadings.commitOrderText(plan));
            add(lines, "plan.commit_steps", plan.commitOrder().size());
            add(lines, "plan.modes", KernelCommitReadings.modesText(plan));
            add(lines, "plan.content_hash", Long.toHexString(plan.contentHash()));
            add(lines, "plan.share_rows", plan.shareTable() == null ? 0
                : plan.shareTable().rows().size());
        }
        JobScheduler scheduler = module.scheduler();
        add(lines, "jobs.observation_only", 1);
        add(lines, "jobs.declared", module.jobDeclarations());
        add(lines, "jobs.intake_depth", module.jobIntake().depth());
        add(lines, "jobs.intake_cap", module.jobIntake().capacity());
        add(lines, "jobs.intake_submitted", module.jobIntake().submitted());
        add(lines, "jobs.intake_refused", module.jobIntake().refused());
        add(lines, "jobs.intake_taken", module.jobIntake().taken());
        add(lines, "jobs.intake_batches", module.jobIntake().takenBatches());
        add(lines, "jobs.dispatched", scheduler.dispatched());
        add(lines, "jobs.settled", scheduler.settledTotal());
        add(lines, "jobs.ready_depth", scheduler.depth());
        add(lines, "jobs.queued_peak", scheduler.queuedPeak());
        add(lines, "jobs.lanes", scheduler.lanes());
        add(lines, "jobs.backpressure_hits", scheduler.backpressureHits());
        add(lines, "jobs.cancelled", scheduler.cancelledTotal());
        add(lines, "jobs.timed_out", scheduler.timedOutTotal());
        ShareMeterPoint meter = module.jobMeter();
        add(lines, "jobs.meter_notes", meter.notes());
        add(lines, "jobs.meter_nanos", meter.nanos());
        add(lines, "jobs.meter_classes", meter.classes());
        add(lines, "jobs.meter_refused", meter.refusedNotes());
        // What the pipeline producer handed over at the freeze that is running, and how much of it
        // carries the artefact a witness needs. A count of rounds is not an artefact, so this reads
        // the candidates it declared apart from the ones that could enter a sealed table.
        add(lines, "jobs.candidate_declarations", module.pipelineJobCandidates());
        add(lines, "jobs.candidates_without_artefact", module.pipelineCandidatesWithoutArtefact());
        CommitLog commits = module.commits();
        CommitLog.Replay replay = module.commitReplay();
        add(lines, "commit.observation_only", 1);
        add(lines, "commit.planes", commits.ringCount());
        add(lines, "commit.ring_capacity", commits.ringCapacity());
        add(lines, "commit.ring_depth", commits.ringDepth());
        add(lines, "commit.watermarks", commits.watermarks());
        add(lines, "commit.entries", commits.sequence());
        add(lines, "commit.accepted", commits.accepted());
        add(lines, "commit.merged", commits.merged());
        add(lines, "commit.intent", commits.intents());
        add(lines, "commit.dropped", commits.dropped());
        add(lines, "commit.retried", commits.retried());
        add(lines, "commit.refused_full", commits.refusedFull());
        add(lines, "commit.unplanned", commits.unplanned());
        add(lines, "commit.order_violations", commits.orderViolations());
        add(lines, "commit.first_divergence_position", commits.firstDivergencePosition());
        add(lines, "commit.plan_order_matches", commits.orderViolations() == 0L ? 1 : 0);
        add(lines, "commit.ticks", commits.ticks());
        add(lines, "commit.ticket_stored", commits.ticketStored());
        add(lines, "commit.ticket_refused", commits.ticketRefused());
        add(lines, "commit.hybrid_order_refusals", commits.hybridOrderRefusals());
        add(lines, "commit.cross_log_refusals", commits.crossLogRefusals());
        add(lines, "commit.stale_ticket_refusals", commits.staleTicketRefusals());
        add(lines, "commit.integrity_faults", commits.integrityFaults());
        add(lines, "commit.held_plans", commits.heldPlans());
        add(lines, "commit.replay_logged_steps", replay == null ? 0 : replay.loggedSteps());
        add(lines, "commit.replay_log_digest", replay == null ? 0L
            : Long.toHexString(replay.logDigest()));
        add(lines, "commit.replay_order_matches", replay == null ? -1
            : (replay.orderMatches() ? 1 : 0));
        for (CommitRing ring : commits.rings()) {
            String prefix = "commit.ring." + safe(ring.worldId()) + "." + safe(ring.domainId()) + ".";
            add(lines, prefix + "depth", ring.depth());
            add(lines, prefix + "capacity", ring.capacity());
            add(lines, prefix + "pushed", ring.pushed());
            add(lines, prefix + "popped", ring.popped());
            add(lines, prefix + "refused_full", ring.refusedFull());
            add(lines, prefix + "permission_refusals", ring.permissionRefusals());
        }
        versionedFace(lines, commits);
        controllerFace(lines, module, commits, commits.effects());
    }

    /** The declared versioned face of the commit log. Every key of it is new and only added: with
     * the face off they read zero or a dash, the keys of the plain log are untouched, and the
     * wiring column says of itself whether anything is bound in this build. */
    private static void versionedFace(List<String> lines, CommitLog commits) {
        KernelCommitReadings.versionedFace(lines, commits);
    }

    private static void controllerFace(List<String> lines, KernelModule module, CommitLog commits,
                                       EffectStore effects) {
        KernelCommitReadings.controllerFace(lines, module, commits, effects);
    }

    private static void budgetStates(List<String> lines, KernelModule module) {
        BudgetStateMachine.Decision decision = module.budgetState();
        BudgetStateMachine machine = module.budgetStates();
        add(lines, "budget.state.observation_only", 1);
        add(lines, "budget.state.phase", BudgetStateMachine.key(machine.phase()));
        add(lines, "budget.state.reason", decision == null ? "unplanned" : decision.reason());
        add(lines, "budget.state.margins_within", decision == null ? -1
            : (decision.marginsWithin() ? 1 : 0));
        add(lines, "budget.state.wait_bound_clean", decision == null ? -1
            : (decision.waitBoundClean() ? 1 : 0));
        add(lines, "budget.state.reserve_within", decision == null ? -1
            : (decision.reserveWithin() ? 1 : 0));
        add(lines, "budget.state.conservation_holds", decision == null ? -1
            : (decision.conservationHolds() ? 1 : 0));
        add(lines, "budget.state.overrun_hits", decision == null ? 0L : decision.overrunHits());
        add(lines, "budget.state.entered_tick", decision == null ? 0L : decision.enteredTick());
        add(lines, "budget.state.normal_ticks", decision == null ? 0L : decision.normalTicks());
        add(lines, "budget.state.degraded_ticks", decision == null ? 0L : decision.degradedTicks());
        add(lines, "budget.state.entered", decision == null ? 0L : decision.enteredCount());
        add(lines, "budget.state.left", decision == null ? 0L : decision.leftCount());
    }

    /** The five rungs of the resource ladder: the four items each carries, the three counters and
     * the return gate. */
    private static void degradation(List<String> lines, KernelModule module) {
        DegradeLadder ladder = module.ladder();
        DegradeLadder.Sign sign = ladder.sign();
        add(lines, "degrade.observation_only", 1);
        add(lines, "degrade.levels", ladder.rungs().size());
        add(lines, "degrade.level_rows", ladder.rungs().size());
        add(lines, "degrade.actions_enabled", sign.actionsEnabled() ? 1 : 0);
        add(lines, "degrade.rollback_ticks", KernelSettings.degradeRollbackTicks());
        add(lines, "degrade.deepest", sign.deepest().name().toLowerCase(Locale.ROOT));
        add(lines, "degrade.entered_tick", sign.enteredTick());
        add(lines, "degrade.ticks_observed", sign.ticksObserved());
        add(lines, "degrade.ticks_clean", sign.cleanTicks());
        add(lines, "degrade.skipped_total", sign.skippedCount());
        add(lines, "degrade.entered_total", ladder.enteredTotal());
        add(lines, "degrade.effective_total", ladder.effectiveTotal());
        add(lines, "degrade.returned_total", ladder.returnedTotal());
        add(lines, "degrade.effective_zero",
            ladder.enteredTotal() > 0L && ladder.effectiveTotal() == 0L ? 1 : 0);
        for (DegradeLadder.Rung rung : ladder.rungs()) {
            String prefix = "degrade.row." + key(rung.level()) + ".";
            add(lines, prefix + "code", rung.code().text());
            add(lines, prefix + "trigger", rung.trigger());
            add(lines, prefix + "action", rung.action());
            add(lines, prefix + "signal", rung.signal());
            add(lines, prefix + "return", rung.returnCondition());
        }
        for (DegradeLadder.Counters counters : ladder.counters()) {
            String prefix = "degrade.row." + key(counters.level()) + ".";
            add(lines, prefix + "entered", counters.entered());
            add(lines, prefix + "effective", counters.effective());
            add(lines, prefix + "returned", counters.returned());
            add(lines, prefix + "in_force", counters.level() == sign.deepest() ? 1 : 0);
        }
        for (DegradeLadder.Rung rung : ladder.rungs()) {
            DegradeLadder.Gate gate = ladder.gate(rung.level(), KernelSettings.degradeRollbackTicks());
            String prefix = "degrade.gate." + key(rung.level()) + ".";
            add(lines, prefix + "window_ticks", gate.windowTicks());
            add(lines, prefix + "clean_ticks", gate.cleanTicks());
            add(lines, prefix + "second_bound", gate.secondBound() ? 1 : 0);
            add(lines, prefix + "second_source", gate.secondSource());
            add(lines, prefix + "second_satisfied", gate.secondSatisfied() ? 1 : 0);
            add(lines, prefix + "ready", gate.ready() ? 1 : 0);
            add(lines, prefix + "blocked_by", gate.blockedBy());
        }
        add(lines, "degrade.skipping_code", RejectCode.TICK_BUDGET_EXHAUSTED.text());
        for (RejectCode code : ladderCodes(ladder)) {
            add(lines, "degrade.code." + code.text(), ladder.codeCount(code));
        }
    }

    private static Set<RejectCode> ladderCodes(DegradeLadder ladder) {
        Set<RejectCode> codes = new LinkedHashSet<>();
        for (DegradeLadder.Rung rung : ladder.rungs()) {
            codes.add(rung.code());
        }
        codes.add(RejectCode.TICK_BUDGET_EXHAUSTED);
        return codes;
    }

    private static String key(DegradeLevel level) {
        return level == null ? "none" : level.name().toLowerCase(Locale.ROOT);
    }

    private static String selfKeys(List<SelfClass> classes) {
        List<String> keys = new ArrayList<>(classes.size());
        for (SelfClass selfClass : classes) {
            keys.add(selfClass.key());
        }
        return join(keys);
    }

    private static String classKeys(List<ShareClass> classes) {
        List<String> keys = new ArrayList<>(classes.size());
        for (ShareClass shareClass : classes) {
            keys.add(shareClass.key());
        }
        return join(keys);
    }

    private static String degradeLevel(SharePlanner shares) {
        DegradeLevel highest = DegradeLevel.NONE;
        for (OverrunRecord record : shares.records()) {
            if (record.wouldDegradeLevel() != null
                && record.wouldDegradeLevel().ordinal() > highest.ordinal()) {
                highest = record.wouldDegradeLevel();
            }
        }
        return highest.name();
    }

    /** The three formal native keys exist only while the kernel and the optional payload are both
     * present; a missing cap is omitted rather than published as a zero. */
    private static void nativeReadings(List<String> lines, KernelModule module) {
        if (!KernelSettings.enabled()) {
            return;
        }
        io.izzel.arclight.common.prts.support.PrtsNativeReadings.Snapshot snapshot =
            io.izzel.arclight.common.prts.support.PrtsNativeReadings.snapshot(module.hostLevel());
        if (snapshot == null) {
            return;
        }
        add(lines, "native.substeps_cap", snapshot.substepsCap());
        add(lines, "native.callback_count", snapshot.callbackCount());
    }

    private static void selfTimers(List<String> lines, KernelModule module) {
        MeterWindow window = module.window();
        add(lines, "self.timer_rows", SelfTimers.timerRows());
        add(lines, "self.window_ticks", window.windowTicks());
        add(lines, "self.warmup", window.warmup() ? 1 : 0);
        add(lines, "self.missing_classes", window.missingClasses());
        add(lines, "self.sample_rate", format(window.sampleRate()));
        add(lines, "self.lost_samples", window.lostSamples());
        add(lines, "self.observe_ms", format(window.observeMs()));
        add(lines, "self.unclassified_ms", format(window.unclassifiedMs()));
        add(lines, "self.total_ms", format(window.totalMs()));
        add(lines, "self.wait_total_ms", format(window.waitTotalMs()));
        add(lines, "self.wait_max_ms", format(window.waitMaxMs()));
        add(lines, "self.wait_observations", window.waitObservations());
        add(lines, "self.machine_ms",
            format(QuotaCostReadings.wallNanos(QuotaCostReadings.QuotaClass.MACHINE) / 1_000_000.0));
        add(lines, "self.machine_calls",
            QuotaCostReadings.calls(QuotaCostReadings.QuotaClass.MACHINE));
        add(lines, "self.device_ms",
            format(QuotaCostReadings.wallNanos(QuotaCostReadings.QuotaClass.DEVICE) / 1_000_000.0));
        add(lines, "self.device_calls",
            QuotaCostReadings.calls(QuotaCostReadings.QuotaClass.DEVICE));
        add(lines, "self.entity_ms",
            format(QuotaCostReadings.wallNanos(QuotaCostReadings.QuotaClass.ENTITY) / 1_000_000.0));
        add(lines, "self.entity_calls",
            QuotaCostReadings.calls(QuotaCostReadings.QuotaClass.ENTITY));
        add(lines, "self.net_ms",
            format(QuotaCostReadings.wallNanos(QuotaCostReadings.QuotaClass.NET) / 1_000_000.0));
        add(lines, "self.net_calls",
            QuotaCostReadings.calls(QuotaCostReadings.QuotaClass.NET));
        for (SelfRow row : window.rows()) {
            String key = row.selfClass().key();
            add(lines, "self." + key + "_ms", format(row.totalMs()));
            add(lines, "self." + key + "_share_pct", format(row.sharePct()));
            add(lines, "self." + key + "_p50_ms", format(row.p50Ms()));
            add(lines, "self." + key + "_p99_ms", format(row.p99Ms()));
        }
        add(lines, "self.asserted_classes", SelfClass.assertedCount());
    }

    /** The fields the domains contribute come through the kernel's own formatting, so a domain names
     * its fields and the readout keeps one shape. */
    private static void domainReadings(List<String> lines, KernelModule module) {
        DomainReadings sink = new DomainReadings() {

            @Override
            public void add(String name, double value) {
                KernelReadings.add(lines, name, format(value));
            }

            @Override
            public void add(String name, long value) {
                KernelReadings.add(lines, name, value);
            }
        };
        for (KernelDomain domain : module.domains()) {
            domain.readings(sink);
        }
    }

    private static void waitPoints(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.waitPoints(lines, module);
    }

    private static void waitContract(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.waitContract(lines, module);
    }

    private static void chunkMaterialization(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.chunkMaterialization(lines, module);
    }

    private static void materializationCallbackThread(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.materializationCallbackThread(lines, module);
    }

    static void worldSignals(List<String> lines, WaitProgress progress) {
        KernelPipelineWaitReadings.worldSignals(lines, progress);
    }

    static void worldSendSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        KernelPipelineWaitReadings.worldSendSignals(lines, readings);
    }

    static void delaySendCount(List<String> lines) {
        KernelPipelineWaitReadings.delaySendCount(lines);
    }

    static void worldLightSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        KernelPipelineWaitReadings.worldLightSignals(lines, readings);
    }

    static void worldGenSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        KernelPipelineWaitReadings.worldGenSignals(lines, readings);
    }

    private static void waitSiteReadings(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.waitSiteReadings(lines, module);
    }

    private static void safety(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.safety(lines, module);
    }

    static String attributionOf(SafetyNet net, List<SafetyNet.ViolationReport> reports,
                                SafetyNet.ViolationKind kind, String siteId) {
        return KernelPipelineWaitReadings.attributionOf(net, reports, kind, siteId);
    }

    private static void exits(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.exits(lines, module);
    }

    private static void pipelineJobs(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.pipelineJobs(lines, module);
    }

    private static void pipelineClaims(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.pipelineClaims(lines, module);
    }

    private static void pipelineRights(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.pipelineRights(lines, module);
    }

    private static void pipelineRows(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.pipelineRows(lines, module);
    }

    private static void tickDigest(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.tickDigest(lines, module);
    }

    private static void arrivalDigest(List<String> lines, KernelModule module) {
        KernelPipelineWaitReadings.arrivalDigest(lines, module);
    }

    private static void worldReadouts(List<String> lines, KernelModule module) {
        if (!KernelSettings.worldSetReadouts()) {
            return;
        }
        WorldSetReadout readout = module.worldSetReadout();
        add(lines, "world.count", readout.worldCount());
        add(lines, "world.id_mismatch", readout.idMismatch());
        add(lines, "world.set_change_events", readout.setChangeEvents());
        add(lines, "world.lifecycle_denied", module.worldLifecycle().deniedCount());
        add(lines, "world.unload_flush", module.unloadFlushCount());
        add(lines, "world.unload_token_reclaim", module.unloadTokenReclaimCount());
        add(lines, "world.unload_arena_return", module.unloadArenaReturnCount());
        add(lines, "world.unload_counted", module.unloadCountedCount());
    }

    /** The regions the loaded chunks of every world fall into: the identity a stability window and
     *  a rollback gate are counted against, and the counters of the three actions this tree does not
     *  take. Every field is an observation request; no gate, verdict or release reads one. */
    private static void regions(List<String> lines, KernelModule module) {
        RegionIdentityObserver regions = module.regionIdentity();
        RegionIdentityObserver.Reading reading = regions.read(module.tickIndex());
        add(lines, "region.observation_only", 1);
        add(lines, "region.count", reading.count());
        add(lines, "region.identity_hash", reading.identityHash());
        add(lines, "region.stability_window_ticks", regions.stabilityWindowTicks());
        add(lines, "region.skip", regions.skip());
        add(lines, "region.rollback_gate_ticks", regions.rollbackGateTicks());
        add(lines, "region.barrier_wait_count", regions.barrierWaitCount());
        add(lines, "region.barrier_wait_source", RegionIdentityObserver.BARRIER_WAIT_SOURCE);
        add(lines, "region.source_installed", regions.installed() ? 1 : 0);
        add(lines, "region.partition_available", reading.available());
        add(lines, "region.worlds", reading.worlds());
        add(lines, "region.chunks", reading.chunks());
        add(lines, "region.partition_reads", reading.partitionReads());
        add(lines, "region.jitter_events", reading.jitterEvents());
        add(lines, "region.last_change_tick", reading.lastChangeTick());
        add(lines, "region.divisions_applied", regions.divisionsApplied());
        for (RegionIdentityObserver.WorldRow world : reading.perWorld()) {
            String prefix = "region.world." + safe(world.worldId()) + ".";
            add(lines, prefix + "components", world.components());
            add(lines, prefix + "chunks", world.chunks());
        }
    }

    private static void control(List<String> lines, KernelModule module) {
        KernelModule.ControlFrame frame = module.control();
        add(lines, "control.tick", frame.tickIndex());
        add(lines, "control.min_margin_ms", format(frame.minMarginMs()));
        add(lines, "control.overrun_hits", frame.overrunHits());
        add(lines, "control.wait_bound_hits", frame.waitBoundHits());
        add(lines, "control.reserve_used_ms", format(frame.reserveUsedMs()));
        add(lines, "control.reserve_remaining_ms", format(frame.reserveRemainingMs()));
        add(lines, "control.degrade_state", frame.degradeState());
        add(lines, "control.degrade_entered_tick", frame.degradeEnteredTick());
    }

    static void add(List<String> lines, String name, Object value) {
        lines.add(name + "=" + value);
    }

    static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    static String join(List<String> values) {
        return values.isEmpty() ? "-" : String.join(",", values);
    }


    /** The real-save observation face: the waits of the server thread inside and between ticks, the
     * mailbox flow of the chunk pipeline, the identity of the save and the counters that mean work
     * was dropped. Every field is an observation request; no gate, verdict or release reads one. */
    private static void loadObservation(List<String> lines, KernelModule module) {
        KernelStallLoadReadings.loadObservation(lines, module);
    }

    private static void fallback(List<String> lines, KernelModule module) {
        KernelStallLoadReadings.fallback(lines, module);
    }

    private static void stallAttribution(List<String> lines, KernelModule module) {
        KernelStallLoadReadings.stallAttribution(lines, module);
    }

    private static void chunkDemand(List<String> lines, KernelModule module) {
        KernelStallLoadReadings.chunkDemand(lines, module);
    }


    static String ms(long nanos) {
        return format(nanos / 1_000_000.0);
    }

    static String safe(String value) {
        if (value == null) {
            return "-";
        }
        StringBuilder builder = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isLetterOrDigit(character) || character == '.' || character == '_'
                || character == '-') {
                builder.append(character);
            } else {
                builder.append('_');
            }
        }
        return builder.toString();
    }
}
