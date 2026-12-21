/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.PipelineWriteClaims;
import io.izzel.arclight.common.prts.kernel.SendDelayAction;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsChunkMaterialization;
import io.izzel.arclight.common.prts.support.PrtsPipelineRows;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.jobs.PipelineRoundJobs;
import io.izzel.arclight.common.prts.kernel.plan.TickPlan;
import io.izzel.arclight.common.prts.kernel.exits.DualExits;
import io.izzel.arclight.common.prts.kernel.safety.SafetyNet;
import io.izzel.arclight.common.prts.kernel.safety.ZeroEffectDetector;
import io.izzel.arclight.common.prts.kernel.sites.WriteClaimTable;
import io.izzel.arclight.common.prts.kernel.sites.WritePath;
import io.izzel.arclight.common.prts.kernel.waitpoints.CoverageReport;
import io.izzel.arclight.common.prts.kernel.waitpoints.SiteInventory.WaitClass;
import io.izzel.arclight.common.prts.kernel.waitpoints.ForcedConvergence;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitPointRegistry;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitProgress;
import io.izzel.arclight.common.prts.kernel.waitpoints.WaitSite;
import io.izzel.arclight.common.prts.kernel.waitpoints.observe.WaitSiteReadings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Wait-point, materialization, safety, exit, pipeline job/claim, and tick/arrival digest formatters. */
final class KernelPipelineWaitReadings {

    private KernelPipelineWaitReadings() {
    }

    static void waitPoints(List<String> lines, KernelModule module) {
        WaitPointRegistry registry = module.waitPoints();
        CoverageReport coverage = registry.reportCoverage();
        KernelReadings.add(lines, "wp.registered_total", coverage.registeredTotal());
        KernelReadings.add(lines, "wp.unregistered", coverage.unregistered());
        KernelReadings.add(lines, "wp.dec19_coverage_pct", KernelReadings.format(coverage.coveragePct()));
        KernelReadings.add(lines, "wp.site_inventory_total", coverage.siteInventoryTotal());
        KernelReadings.add(lines, "wp.forced_convergence", coverage.forcedConvergence());
        // The two class totals are the ones an acceptance line names; the per-row counters are
        // published beside them under their own prefix, because one row carries call sites of both
        // classes and a per-row total cannot say whether every class was walked.
        for (WaitClass waitClass : WaitClass.classified()) {
            KernelReadings.add(lines, "wp.injection_walkthrough_" + waitClass.key(),
                registry.walkthroughOf(waitClass));
        }
        KernelReadings.add(lines, "wp.walkthrough.classes", WaitClass.classified().size());
        KernelReadings.add(lines, "wp.walkthrough.unclassified",
            registry.walkthroughOf(WaitClass.UNCLASSIFIED));
        for (Map.Entry<String, Integer> entry : coverage.injectionWalkthrough().entrySet()) {
            KernelReadings.add(lines, "wp.walkthrough." + entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Long> entry : registry.progressReadings().entrySet()) {
            KernelReadings.add(lines, "wp.progress." + entry.getKey(), entry.getValue());
        }
        KernelReadings.add(lines, "wp.unregistered_todo", registry.unregisteredTodo().size());
        KernelReadings.add(lines, "wp.site_inventory_total", coverage.siteInventoryTotal());
        KernelReadings.add(lines, "wp.site_registered", coverage.siteRegistered());
        KernelReadings.add(lines, "wp.site_unregistered", coverage.siteUnregistered());
        KernelReadings.add(lines, "wp.site_uncovered", coverage.siteUncoveredIds().size());
        KernelReadings.add(lines, "wp.site_coverage_pct", KernelReadings.format(coverage.siteCoveragePct()));
        KernelReadings.add(lines, "wp.site_call_sites", registry.sites().callSites());
        KernelReadings.add(lines, "wp.site_pending_list", KernelReadings.join(coverage.sitePendingElements()));
        KernelReadings.add(lines, "wp.site_unregistered_list", KernelReadings.join(registry.sites().observedWithoutRow()));
        KernelReadings.add(lines, "wp.site_uncovered_list", KernelReadings.join(coverage.siteUncoveredIds()));
        for (WaitSite site : registry.sites().sites()) {
            String prefix = "wp.site." + KernelReadings.safe(site.siteId()) + ".";
            KernelReadings.add(lines, prefix + "wp", site.wpId());
            KernelReadings.add(lines, prefix + "phase", site.tickPhase());
            KernelReadings.add(lines, prefix + "share_class", site.shareClass());
            KernelReadings.add(lines, prefix + "calls", site.callSites());
        }
        KernelReadings.add(lines, "wait.cap_defined", KernelSettings.waitBoundMs() > 0 ? 1 : 0);
        KernelReadings.add(lines, "wait.bound_ms", KernelSettings.waitBoundMs());
        KernelReadings.add(lines, "wait.max_ms", registry.maxWaitMs());
        KernelReadings.add(lines, "wait.overrun", registry.waitOverrunCount());
        KernelReadings.add(lines, "wait.observed", registry.observationCount());
        waitSiteReadings(lines, module);
        waitContract(lines, module);
    }

    /** The dependency-contract side of the registry: the nine rows the contract writes down, the four
     * items each row carries, the signal reading each row publishes and the bound-action gate. These
     * fields are observation requests; no verdict reads them. */
    static void waitContract(List<String> lines, KernelModule module) {
        WaitPointRegistry registry = module.waitPoints();
        WaitPointRegistry.NineRows nine = registry.nineRows();
        KernelReadings.add(lines, "wp.observation_only", 1);
        KernelReadings.add(lines, "wp.nine_rows", nine.rows());
        KernelReadings.add(lines, "wp.nine_rows_contract", nine.contractRows());
        KernelReadings.add(lines, "wp.nine_rows_aligned", nine.aligned() ? 1 : 0);
        KernelReadings.add(lines, "wp.nine_rows_unserved", KernelReadings.join(nine.unserved()));
        KernelReadings.add(lines, "wp.nine_rows_appended", KernelReadings.join(nine.appended()));
        for (WaitPointRegistry.WaitPointEntry row : registry.rows()) {
            String prefix = "wp.row." + KernelReadings.safe(row.wpId()) + ".";
            KernelReadings.add(lines, prefix + "key", row.wpId());
            KernelReadings.add(lines, prefix + "producer", row.producer());
            KernelReadings.add(lines, prefix + "signal_kind", row.signal().kind().name());
            KernelReadings.add(lines, prefix + "signal_field", row.signal().fieldRef());
            KernelReadings.add(lines, prefix + "timeout_action", row.timeoutAction());
            KernelReadings.add(lines, prefix + "degrade_to", row.degradeTo());
            KernelReadings.add(lines, prefix + "overrun", registry.overrunOf(row.wpId()));
        }
        for (WaitProgress.Reading reading : registry.progress().readings()) {
            String prefix = "wp.signal." + KernelReadings.safe(reading.wpId()) + ".";
            KernelReadings.add(lines, prefix + "kind", reading.kind().name());
            KernelReadings.add(lines, prefix + "bound", reading.bound() ? 1 : 0);
            KernelReadings.add(lines, prefix + "source", KernelReadings.safe(reading.source()));
            KernelReadings.add(lines, prefix + "value", reading.value());
            KernelReadings.add(lines, prefix + "delta", reading.delta());
        }
        worldSignals(lines, registry.progress());
        worldSendSignals(lines, registry.progress().worldReadings("send"));
        delaySendCount(lines);
        KernelReadings.add(lines, "wp.signal_rows", registry.progress().declaredCount());
        KernelReadings.add(lines, "wp.signal_bound", registry.progress().boundCount());
        chunkMaterialization(lines, module);
        materializationCallbackThread(lines, module);
        KernelReadings.add(lines, "wait.refuse_unregistered", KernelSettings.refuseUnregisteredWaits() ? 1 : 0);
        KernelReadings.add(lines, "wait.refused_unregistered", registry.refusedUnregistered());
        ForcedConvergence gate = registry.convergence();
        KernelReadings.add(lines, "wp.convergence_reached", gate.reached());
        KernelReadings.add(lines, "wp.convergence_effective", gate.effective());
        ForcedConvergence.Rollback rollback =
            gate.rollback(ForcedConvergence.ROLLBACK_WINDOW_TICKS);
        KernelReadings.add(lines, "wp.rollback_window_ticks", rollback.windowTicks());
        KernelReadings.add(lines, "wp.rollback_ticks_observed", rollback.ticksObserved());
        KernelReadings.add(lines, "wp.rollback_ticks_clean", rollback.ticksClean());
        KernelReadings.add(lines, "wp.rollback_ready", rollback.ready() ? 1 : 0);
    }

    /** The producer of one row's declared progress signal: the value it counted for the
     * materialized chunks of each world, the move since the previous export, the state the signal
     * is in, and what the producer refused to count. The markers the producer has to stamp - the
     * world, the generation status, the generation cycle and the tick - are read from the newest
     * completion it accepted. */
    static void chunkMaterialization(List<String> lines, KernelModule module) {
        ChunkMaterializationObserver producer = module.chunkMaterialization();
        ChunkMaterializationObserver.Reading reading = producer.read();
        KernelReadings.add(lines, "wp.progress.chunk.source", reading.source());
        KernelReadings.add(lines, "wp.progress.chunk.bound", reading.bound() ? 1 : 0);
        KernelReadings.add(lines, "wp.progress.chunk.value", reading.value());
        KernelReadings.add(lines, "wp.progress.chunk.delta", reading.delta());
        KernelReadings.add(lines, "wp.progress.chunk.state", reading.state().name());
        KernelReadings.add(lines, "wp.progress.chunk.events", reading.events());
        KernelReadings.add(lines, "wp.progress.chunk.duplicates", reading.duplicates());
        KernelReadings.add(lines, "wp.progress.chunk.cross_world", reading.crossWorld());
        KernelReadings.add(lines, "wp.progress.chunk.cross_tick", reading.crossTick());
        KernelReadings.add(lines, "wp.progress.chunk.non_monotonic", reading.nonMonotonic());
        KernelReadings.add(lines, "wp.progress.chunk.folded_ticks", producer.foldedTicks());
        KernelReadings.add(lines, "wp.progress.chunk.violations", producer.violations().size());
        ChunkMaterializationObserver.Event last = producer.lastEvent();
        KernelReadings.add(lines, "wp.progress.chunk.world", last == null ? "-" : last.worldId());
        KernelReadings.add(lines, "wp.progress.chunk.status", last == null ? "-" : last.status());
        KernelReadings.add(lines, "wp.progress.chunk.generation", last == null ? "-" : last.generation());
        KernelReadings.add(lines, "wp.progress.chunk.tick", last == null ? "-" : last.tick());
        for (String world : producer.worlds()) {
            String prefix = "wp.progress.chunk.world." + KernelReadings.safe(world) + ".";
            KernelReadings.add(lines, prefix + "materialized", producer.worldTotal(world));
            for (Map.Entry<Long, Long> group : producer.tickGroups(world).entrySet()) {
                KernelReadings.add(lines, prefix + "tick." + group.getKey(), group.getValue());
            }
        }
    }

    /** The thread the completion callbacks of the chunk materialization ran on, next to the thread
     * the running server itself owns: the newest callback is published as a pair of named readings,
     * and every path, thread and world keeps its own count beside it, so a second thread or a second
     * world can never be hidden behind one last value. The thread id is a process-local diagnostic
     * only - it is not an identity, not part of an order, and never compared across runs. */
    static void materializationCallbackThread(List<String> lines, KernelModule module) {
        ChunkMaterializationObserver producer = module.chunkMaterialization();
        ChunkMaterializationObserver.CallbackReading reading = producer.callbackThreads();
        String prefix = "pipeline.materialization.callback_thread.";
        KernelReadings.add(lines, prefix + "identity_source", PrtsChunkMaterialization.SERVER_THREAD_SOURCE);
        KernelReadings.add(lines, prefix + "is_server", reading.lastServerOwned() ? 1 : 0);
        KernelReadings.add(lines, prefix + "id", reading.calls() == 0L ? "-" : reading.lastThreadId());
        KernelReadings.add(lines, prefix + "world", reading.lastWorldId());
        KernelReadings.add(lines, prefix + "last_path",
            reading.lastPath() == null ? "-" : reading.lastPath().name());
        KernelReadings.add(lines, prefix + "calls", reading.calls());
        KernelReadings.add(lines, prefix + "server_owned", reading.serverOwned());
        KernelReadings.add(lines, prefix + "off_server", reading.offServer());
        KernelReadings.add(lines, prefix + "registered_late", reading.registeredLate());
        KernelReadings.add(lines, prefix + "failed", reading.failed());
        KernelReadings.add(lines, prefix + "identity_unknown", reading.unknownIdentity());
        KernelReadings.add(lines, prefix + "report_failures", PrtsChunkMaterialization.callbackFailures());
        KernelReadings.add(lines, prefix + "threads", reading.threads());
        KernelReadings.add(lines, prefix + "folded_threads", reading.foldedThreads());
        KernelReadings.add(lines, prefix + "worlds", reading.worlds());
        KernelReadings.add(lines, prefix + "folded_worlds", reading.foldedWorlds());
        long paths = 0L;
        for (Map.Entry<ChunkMaterializationObserver.CallbackPath, Long> entry
                : reading.byPath().entrySet()) {
            paths += entry.getValue();
            KernelReadings.add(lines, prefix + "path." + entry.getKey().name().toLowerCase(Locale.ROOT),
                entry.getValue());
        }
        KernelReadings.add(lines, prefix + "paths_total", paths);
        for (Map.Entry<Long, Long> entry : producer.callbackThreadCounts().entrySet()) {
            KernelReadings.add(lines, prefix + "thread." + entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, Long> entry : producer.callbackWorldCounts().entrySet()) {
            KernelReadings.add(lines, prefix + "world." + KernelReadings.safe(entry.getKey()), entry.getValue());
        }
    }

    /** Reads the per-world progress once and hands the same list to both emitters: reading the
     * source twice would advance its previous deltas and make the second family read a zero. */
    static void worldSignals(List<String> lines, WaitProgress progress) {
        List<WaitProgress.WorldReading> readings = progress.worldReadings("gen");
        worldGenSignals(lines, readings);
        worldLightSignals(lines, readings);
    }

    /** Adds the explicit per-world send-ready readings. Only worlds with a positive send-ready
     * count are emitted; absent/stale/untracked worlds emit no pair and no zero. */
    static void worldSendSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        for (WaitProgress.WorldReading reading : readings) {
            if (reading.value() <= 0L) {
                continue;
            }
            String prefix = "wp.signal.send." + KernelReadings.safe(reading.worldId()) + ".";
            KernelReadings.add(lines, prefix + "value", reading.value());
            KernelReadings.add(lines, prefix + "delta", reading.delta());
        }
    }

    /** Emits the one formal delayed-send pass count only while the action is installed. */
    static void delaySendCount(List<String> lines) {
        if (SendDelayAction.installed()) {
            KernelReadings.add(lines, "delay.send_count", SendDelayAction.delayedPasses());
        }
    }

    /** Adds the explicit per-world light readings of the same world progress view. It publishes
     * only worlds whose light count is positive; an absent or stale world emits no pair and no zero.
     */
    static void worldLightSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        for (WaitProgress.WorldReading reading : readings) {
            if (reading.lightValue() <= 0L) {
                continue;
            }
            String prefix = "wp.signal.light." + KernelReadings.safe(reading.worldId()) + ".";
            KernelReadings.add(lines, prefix + "value", reading.lightValue());
            KernelReadings.add(lines, prefix + "delta", reading.lightDelta());
        }
    }

    /** Adds the explicit per-world generation readings of the gen row. It publishes only worlds
     * whose generation count is positive; a light-only world does not publish a gen zero. */
    static void worldGenSignals(List<String> lines, List<WaitProgress.WorldReading> readings) {
        for (WaitProgress.WorldReading reading : readings) {
            if (reading.value() <= 0L) {
                continue;
            }
            String prefix = "wp.signal.gen." + KernelReadings.safe(reading.worldId()) + ".";
            KernelReadings.add(lines, prefix + "value", reading.value());
            KernelReadings.add(lines, prefix + "delta", reading.delta());
        }
    }

    static void waitSiteReadings(List<String> lines, KernelModule module) {
        WaitSiteReadings readings = module.waitSites().readings();
        KernelReadings.add(lines, "wait.over_one_tick", readings.overOneTickTotal());
        KernelReadings.add(lines, "wait.forced_convergence_candidates", readings.convergenceCandidateTotal());
        for (int index = 0; index < readings.siteCount(); index++) {
            String siteId = KernelReadings.safe(readings.siteIds()[index]);
            String prefix = "wait.site." + siteId + ".";
            KernelReadings.add(lines, "wait.observed_by_site." + siteId, readings.observed(index));
            KernelReadings.add(lines, "wait.ms_by_site." + siteId,
                KernelReadings.format(readings.observedNanos(index) / 1_000_000.0));
            KernelReadings.add(lines, prefix + "wait_point",
                module.waitSites().waitPointId(index) == null ? "UNREGISTERED"
                    : module.waitSites().waitPointId(index));
            KernelReadings.add(lines, prefix + "call_site",
                module.waitSites().callSiteRef(index) == null ? "unknown"
                    : module.waitSites().callSiteRef(index));
            KernelReadings.add(lines, prefix + "max_ms", readings.maxMs(index));
            KernelReadings.add(lines, prefix + "over_one_tick", readings.overOneTick(index));
            KernelReadings.add(lines, prefix + "forced_convergence_candidates",
                readings.convergenceCandidates(index));
        }
    }

    /** The safety net: the five kinds on both dimensions, the cascade of the newest window and the
     * zero-effect verdict of every rung. Every field is an observation request; no gate reads one. */
    static void safety(List<String> lines, KernelModule module) {
        SafetyNet net = module.safety();
        ZeroEffectDetector zeroEffect = module.zeroEffect();
        SafetyNet.Cascade cascade = net.cascade();
        List<SafetyNet.ViolationReport> reports = module.safetyReports();
        KernelReadings.add(lines, "safety.observation_only", 1);
        KernelReadings.add(lines, "safety.enabled", KernelSettings.safetyNet() ? 1 : 0);
        KernelReadings.add(lines, "safety.kinds", SafetyNet.ViolationKind.kindCount());
        KernelReadings.add(lines, "safety.escalation_switch", net.switchEnabled() ? 1 : 0);
        KernelReadings.add(lines, "safety.escalation_off_by_default", KernelSettings.safetyDegrade() ? 0 : 1);
        KernelReadings.add(lines, "safety.cascade_cap", cascade.cap());
        KernelReadings.add(lines, "safety.cascade_depth", cascade.depth());
        KernelReadings.add(lines, "safety.cascade_steps", cascade.steps());
        KernelReadings.add(lines, "safety.cascade_capped", cascade.capped());
        KernelReadings.add(lines, "safety.cascade_stopped", cascade.stopped());
        KernelReadings.add(lines, "safety.violations_total", net.total());
        KernelReadings.add(lines, "safety.evidence_empty", net.evidenceEmpty());
        KernelReadings.add(lines, "safety.escalated", net.escalated());
        for (SafetyNet.KindCounts counts : net.kinds()) {
            SafetyNet.ViolationKind kind = SafetyNet.ViolationKind.of(counts.kind());
            String prefix = "safety.kind." + counts.kind() + ".";
            KernelReadings.add(lines, prefix + "code", kind == null ? "none" : kind.code().text());
            KernelReadings.add(lines, prefix + "detector", kind == null ? "none" : kind.detector());
            KernelReadings.add(lines, prefix + "total", counts.total());
            KernelReadings.add(lines, prefix + "escalated", counts.escalated());
            // The two dimensions are read on the union of the sites and the worlds seen in this
            // run, so a kind with nothing on a column still gets the column and reads zero there.
            // A row is attributed to the last declared domain filed at it, and to the family of its
            // site key when none was; only a declared domain makes the row evidence about that
            // domain. The kept attribution is reset with the net, not with a quiet review.
            List<SafetyNet.Cell> siteCells = net.readSite(kind);
            List<SafetyNet.Cell> worldCells = net.readWorld(kind);
            int attributed = 0;
            int siteZeros = 0;
            for (SafetyNet.Cell cell : siteCells) {
                String attribution = attributionOf(net, reports, kind, cell.key());
                KernelReadings.add(lines, prefix + "site." + KernelReadings.safe(cell.key()), cell.count());
                KernelReadings.add(lines, prefix + "site." + KernelReadings.safe(cell.key()) + ".domain", attribution);
                attributed = attributed + (net.isDomain(attribution) ? 1 : 0);
                siteZeros = siteZeros + (cell.count() == 0L ? 1 : 0);
            }
            int worldZeros = 0;
            for (SafetyNet.Cell cell : worldCells) {
                KernelReadings.add(lines, prefix + "world." + KernelReadings.safe(cell.key()), cell.count());
                KernelReadings.add(lines, prefix + "world." + KernelReadings.safe(cell.key()) + ".domain",
                    SafetyNet.domainOf(cell.key()));
                worldZeros = worldZeros + (cell.count() == 0L ? 1 : 0);
            }
            KernelReadings.add(lines, prefix + "site_count", siteCells.size());
            KernelReadings.add(lines, prefix + "site_zero_rows", siteZeros);
            KernelReadings.add(lines, prefix + "world_count", worldCells.size());
            KernelReadings.add(lines, prefix + "world_zero_rows", worldZeros);
            // The one dimensional row and the two dimensional rows have to recompute into each
            // other; the reading publishes both halves so the identity is checkable from the file.
            KernelReadings.add(lines, prefix + "site_sum", net.siteBound(kind));
            KernelReadings.add(lines, prefix + "world_sum", net.worldBound(kind));
            KernelReadings.add(lines, prefix + "site_equals_total", net.siteBound(kind) == counts.total() ? 1 : 0);
            KernelReadings.add(lines, prefix + "world_equals_total",
                net.worldBound(kind) == counts.total() ? 1 : 0);
            KernelReadings.add(lines, prefix + "domain_rows", attributed);
            KernelReadings.add(lines, prefix + "attribution",
                attributed > 0 ? "real-domain" : "no-domain-attribution");
        }
        KernelReadings.add(lines, "safety.domains_declared", net.domains().size());
        KernelReadings.add(lines, "safety.dimension_conservation_ok", net.conservationHolds() ? 1 : 0);
        KernelReadings.add(lines, "safety.dimension_equations",
            "site_sum(kind) = world_sum(kind) = total(kind) for every kind");
        KernelReadings.add(lines, "safety.zero_effect.window_ticks", KernelSettings.safetyZeroEffectTicks());
        KernelReadings.add(lines, "safety.zero_effect.detected", zeroEffect.zeroEffectTotal());
        KernelReadings.add(lines, "safety.zero_effect.changed", zeroEffect.changedTotal());
        KernelReadings.add(lines, "safety.zero_effect.unproven", zeroEffect.unprovenTotal());
        KernelReadings.add(lines, "safety.zero_effect.pending", zeroEffect.pending());
        KernelReadings.add(lines, "safety.zero_effect.last_states", KernelReadings.join(zeroEffect.lastStates()));
        KernelReadings.add(lines, "safety.zero_effect.criterion",
            "zero_effect := entered>0 and effective>0 and metric(window)-metric(entry)==0");
    }

    /** The attribution of one site row: the last declared domain filed at this site of this kind,
     * the domain the newest review names, or the family its site key carries. Only a declared domain
     * is ever read as one; a quiet review does not erase the evidence the cumulative row retains. */
    static String attributionOf(SafetyNet net, List<SafetyNet.ViolationReport> reports,
                                SafetyNet.ViolationKind kind, String siteId) {
        String kept = net.siteDomain(kind, siteId);
        if (net.isDomain(kept)) {
            return kept;
        }
        // A caller that only has this tick's reports still gets a domain from them; production needs
        // no second lookup because the kept site attribution above already answers.
        for (SafetyNet.ViolationReport report : reports) {
            if (report.kind() == kind && siteId.equals(report.siteId())
                && net.isDomain(report.domainKey())) {
                return report.domainKey();
            }
        }
        return SafetyNet.domainOf(siteId);
    }

    /** The two exits: the frame each published last, the fields they share and the two guards that
     * keep them apart. Every field is an observation request; no gate reads one. */
    static void exits(List<String> lines, KernelModule module) {
        DualExits exits = module.exits();
        DualExits.Frame control = exits.control();
        DualExits.Frame judgement = exits.judgement();
        DualExits.SameSource same = exits.sameSource();
        KernelReadings.add(lines, "exit.observation_only", 1);
        KernelReadings.add(lines, "exit.enabled", KernelSettings.dualExits() ? 1 : 0);
        KernelReadings.add(lines, "exit.window_ticks", exits.windowTicks());
        KernelReadings.add(lines, "exit.control_frames", exits.controlFrames());
        KernelReadings.add(lines, "exit.judgement_frames", exits.judgementFrames());
        KernelReadings.add(lines, "exit.control.complete", control.complete() ? 1 : 0);
        KernelReadings.add(lines, "exit.control.tick", control.tickIndex());
        KernelReadings.add(lines, "exit.control.missing", KernelReadings.join(control.missing()));
        for (DualExits.Reading reading : control.readings()) {
            KernelReadings.add(lines, "exit.control." + reading.name(), reading.text());
            KernelReadings.add(lines, "exit.control." + reading.name() + ".origin", reading.origin());
            KernelReadings.add(lines, "exit.control." + reading.name() + ".group",
                reading.group().name().toLowerCase(Locale.ROOT));
        }
        KernelReadings.add(lines, "exit.judgement.complete", judgement.complete() ? 1 : 0);
        KernelReadings.add(lines, "exit.judgement.tick", judgement.tickIndex());
        KernelReadings.add(lines, "exit.judgement.first_tick", judgement.firstTick());
        KernelReadings.add(lines, "exit.judgement.window_ticks", judgement.windowTicks());
        KernelReadings.add(lines, "exit.judgement.missing", KernelReadings.join(judgement.missing()));
        for (DualExits.Reading reading : judgement.readings()) {
            KernelReadings.add(lines, "exit.judgement." + reading.name(), reading.text());
        }
        for (DualExits.Reading reading : judgement.tail()) {
            KernelReadings.add(lines, "exit.judgement.tail." + reading.name(), reading.text());
        }
        KernelReadings.add(lines, "exit.same_source.control_tick", same.controlTick());
        KernelReadings.add(lines, "exit.same_source.judgement_tick", same.judgementTick());
        KernelReadings.add(lines, "exit.same_source.fields", same.fields());
        KernelReadings.add(lines, "exit.same_source.same_origin", same.sameOrigin());
        KernelReadings.add(lines, "exit.same_source.same_value", same.sameValue());
        KernelReadings.add(lines, "exit.same_source.equal", same.equal() ? 1 : 0);
        for (DualExits.CrossCheck check : same.checks()) {
            String prefix = "exit.same_source." + check.name() + ".";
            KernelReadings.add(lines, prefix + "origin", check.origin());
            KernelReadings.add(lines, prefix + "control", check.control());
            KernelReadings.add(lines, prefix + "judgement", check.judgement());
            KernelReadings.add(lines, prefix + "equal", check.equal() ? 1 : 0);
        }
        for (Map.Entry<String, Boolean> group : exits.groups().entrySet()) {
            KernelReadings.add(lines, "exit.group." + group.getKey(), group.getValue() ? 1 : 0);
        }
        KernelReadings.add(lines, "exit.control_window_feeds", exits.controlWindowFeeds());
        KernelReadings.add(lines, "exit.judgement_write_dependencies", exits.judgementWriteDependencies());
        KernelReadings.add(lines, "exit.missing_total", exits.missingTotal());
    }

    /** The jobs the chunk pipeline's own rounds were declared as: how many rounds were read, how
     * many declared nothing because no world was read for their mailbox, and which declaration each
     * node of the newest plan came from. A node of that domain the drain has no declaration for is
     * counted apart instead of being read as traced. */
    static void pipelineJobs(List<String> lines, KernelModule module) {
        PipelineRoundJobs jobs = module.pipelineJobs();
        KernelReadings.add(lines, "r02.enabled", KernelSettings.pipelineJobs() && KernelSettings.tickPlan() ? 1 : 0);
        KernelReadings.add(lines, "r02.windows", jobs.windows());
        KernelReadings.add(lines, "r02.rounds_seen", jobs.roundsSeen());
        KernelReadings.add(lines, "r02.rounds_unplaced", jobs.roundsUnplaced());
        KernelReadings.add(lines, "r02.tasks_seen", jobs.tasksSeen());
        KernelReadings.add(lines, "r02.jobs_declared", jobs.declared());
        KernelReadings.add(lines, "r02.jobs_refused", jobs.refused());
        KernelReadings.add(lines, "r02.rounds_covered", jobs.coveredRounds());
        KernelReadings.add(lines, "r02.last_declared", jobs.lastDeclared());
        KernelReadings.add(lines, "r02.last_rounds", jobs.lastRounds());
        if (KernelSettings.r02IdentityDigest()) {
            KernelReadings.add(lines, "r02.identity_digest", jobs.identityDigest());
            KernelReadings.add(lines, "r02.identity_entries", jobs.identityEntries());
        }
        KernelReadings.add(lines, "r02.dispatch_handed_out", module.lastDispatchHandedOut());
        // Chunk-pipeline rows: every submit at the sorter's host entry is one host-ticked row,
        // whatever its placement; every task a freeze claimed into a batch is one owned row.
        // Both reset with the readings, so a window delta is the numerator/denominator pair.
        KernelReadings.add(lines, "host_ticked_rows",
            io.izzel.arclight.common.prts.support.PrtsPipelineBatches.hostTickedCount());
        KernelReadings.add(lines, "owned_rows", module.pipelineBatches().claimedTaskCount());
        TickPlan plan = module.plans().latest();
        List<String> traced = new ArrayList<>();
        int nodes = 0;
        if (plan != null && plan.graph() != null) {
            for (JobGraph.Node node : plan.graph().nodes()) {
                if (!PipelineRoundJobs.DOMAIN.equals(node.domainId())) {
                    continue;
                }
                nodes++;
                PipelineRoundJobs.Trace trace = jobs.traceOf(node.key());
                if (trace == null) {
                    continue;
                }
                traced.add("key=" + node.key() + "|world=" + trace.worldId() + "|mailbox="
                    + trace.mailbox() + "|rounds=" + trace.rounds() + "|handle=" + trace.handle()
                    + "|position=" + node.position() + "|batch_bound=" + node.batchBound()
                    + "|write_set=" + domainRefs(node.writeSet()) + "|owner_demand="
                    + ownerDemands(node.ownerDemands()));
            }
        }
        KernelReadings.add(lines, "r02.plan_nodes", nodes);
        KernelReadings.add(lines, "r02.nodes_traced", traced.size());
        KernelReadings.add(lines, "r02.nodes_without_declaration", nodes - traced.size());
        for (int index = 0; index < traced.size(); index++) {
            KernelReadings.add(lines, "r02.node." + (index + 1), traced.get(index));
        }
    }

    /** The claim a declared write set became, one row per job the plan carries: the write set the
     * claim table translated out of that declaration, the version the slot names and the writes the
     * span landed. Zero values are published too, so a face nothing claimed is readable as the
     * absence of a claim and not as a missing row. */
    static void pipelineClaims(List<String> lines, KernelModule module) {
        PipelineWriteClaims claims = module.claims();
        KernelReadings.add(lines, "r02.claim.enabled", claims.enabled() ? 1 : 0);
        KernelReadings.add(lines, "r02.claim.table_domains", WriteClaimTable.domains().size());
        KernelReadings.add(lines, "r02.claim.table_paths", WriteClaimTable.PATHS);
        KernelReadings.add(lines, "r02.claim.table_rows",
            String.join(",", WriteClaimTable.pathsOf(WriteClaimTable.CHUNK_PIPELINE)));
        KernelReadings.add(lines, "r02.claim.declared", claims.declaredCount());
        KernelReadings.add(lines, "r02.claim.active", claims.active());
        KernelReadings.add(lines, "r02.claim.open_windows", claims.openWindows());
        if (claims.enabled()) {
            // The frame total is published only while the window is on: with the table off no window
            // is open, so the reading has nothing to name and the face stays as it was.
            KernelReadings.add(lines, "r02.claim.open_window_frames", claims.openWindowFrames());
        }
        KernelReadings.add(lines, "r02.claim.seated", claims.seatedCount());
        KernelReadings.add(lines, "r02.claim.disarmed", claims.disarmedCount());
        KernelReadings.add(lines, "r02.claim.swept", claims.sweptCount());
        KernelReadings.add(lines, "r02.claim.refused", claims.refusedCount());
        KernelReadings.add(lines, "r02.claim.windows_unclaimed", claims.unclaimedWindowCount());
        KernelReadings.add(lines, "r02.claim.windows_unplaced", claims.unplacedWindowCount());
        KernelReadings.add(lines, "r02.claim.windows_off_thread", claims.offThreadWindowCount());
        KernelReadings.add(lines, "r02.claim.last_unclaimed_window",
            claims.lastWindow().isEmpty() ? "none" : claims.lastWindow());
        KernelReadings.add(lines, "r02.claim.landed_writes", claims.landedWriteCount());
        KernelReadings.add(lines, "r02.claim.reported_batches", claims.reportedBatchCount());
        KernelReadings.add(lines, "r02.claim.landed_without_node", claims.landedWithoutNodeCount());
        KernelReadings.add(lines, "r02.claim.unclaimed_domain", claims.unclaimedDomainCount());
        KernelReadings.add(lines, "r02.claim.foreign_ref", claims.foreignRefCount());
        KernelReadings.add(lines, "r02.claim.empty_write_set", claims.emptyWriteSetCount());
        KernelReadings.add(lines, "r02.claim.no_mailbox", claims.noMailboxCount());
        KernelReadings.add(lines, "r02.claim.no_demand", claims.noDemandCount());
        KernelReadings.add(lines, "r02.claim.no_world", claims.noWorldCount());
        KernelReadings.add(lines, "r02.claim.no_version", claims.noVersionCount());
        KernelReadings.add(lines, "r02.claim.no_epoch", claims.noEpochCount());
        List<PipelineWriteClaims.Claim> rows = claims.claims();
        for (int index = 0; index < rows.size(); index++) {
            PipelineWriteClaims.Claim claim = rows.get(index);
            KernelReadings.add(lines, "r02.claim.node." + (index + 1), "key=" + claim.nodeKey() + "|world="
                + claim.worldId() + "|mailbox=" + claim.mailbox() + "|domain=" + claim.domainId()
                + "|plan_sequence=" + claim.planSequence() + "|position=" + claim.position()
                + "|write_set=" + String.join(",", claim.writeSet()) + "|expected_version="
                + claim.expectedVersion() + "|world_epoch=" + claim.worldEpoch() + "|expire_tick="
                + claim.expireTick() + "|holder=" + claim.holderSiteId() + "|landed="
                + claims.landedOf(claim.nodeKey()));
        }
    }

    /** The write rights the jobs of the chunk pipeline hold, reviewed against the write sets their
     * own declarations froze: which key holds a credential, whether the version it names is the one
     * the slot of that key carries, whether the domains actually held are covered by the declared
     * sets, and whether an observed domain set has a writer the write face could attribute it to. A
     * right is not a write: nothing here counts a landing. */
    static void pipelineRights(List<String> lines, KernelModule module) {
        long blockWrites = module.guard().counters().attemptsAt(WritePath.BLOCK_WRITE);
        PipelineRightReview.Review review = PipelineRightReview.of(module.plans().latest(),
            module.owners(), module.versionSlots(), module.ownerGrants(), blockWrites,
            module.controlledSlots().slots());
        lines.addAll(review.lines());
    }

    /** The write domains one node carries, each as its world, domain and level. */
    private static String domainRefs(List<JobDeclaration.DomainRef> refs) {
        StringBuilder text = new StringBuilder();
        for (JobDeclaration.DomainRef ref : refs) {
            if (text.length() > 0) {
                text.append(',');
            }
            text.append(ref.worldId()).append('/').append(ref.domainId()).append('@').append(ref.level());
        }
        return text.length() == 0 ? "-" : text.toString();
    }

    /** The write rights one node asks to hold, each as its level, holder and hold window. */
    private static String ownerDemands(List<JobDeclaration.OwnerDemand> demands) {
        StringBuilder text = new StringBuilder();
        for (JobDeclaration.OwnerDemand demand : demands) {
            if (text.length() > 0) {
                text.append(',');
            }
            text.append(demand.worldId()).append('/').append(demand.level()).append('/')
                .append(demand.domainId()).append('/').append(demand.holderKind()).append('/')
                .append(demand.holderSiteId()).append('@').append(demand.holdTicks());
        }
        return text.length() == 0 ? "-" : text.toString();
    }

    /** The chunk pipeline's own rows, counted where the pipeline runs them. Observation only: the
     * two class rows the batch interface of the chunk pipeline would carry, the widened host row
     * total they are read against, and the mailbox split behind them. */
    static void pipelineRows(List<String> lines, KernelModule module) {
        PipelineRowObserver rows = module.pipelineRows();
        KernelReadings.add(lines, "pipeline.row_tap_installed", PrtsPipelineRows.installed() ? 1 : 0);
        for (String bucket : PipelineRowObserver.buckets()) {
            KernelReadings.add(lines, "pipeline.mailbox." + bucket + ".tasks", rows.tasks(bucket));
            KernelReadings.add(lines, "pipeline.mailbox." + bucket + ".task_ms",
                KernelReadings.format(rows.taskNanos(bucket) / 1_000_000.0));
            KernelReadings.add(lines, "pipeline.mailbox." + bucket + ".rounds", rows.rounds(bucket));
        }
        KernelReadings.add(lines, "pipeline.mailbox.tasks_total", rows.tasksTotal());
        KernelReadings.add(lines, "pipeline.mailbox.rounds_total", rows.roundsTotal());
        long worldgen = rows.tasks(PipelineRowObserver.WORLDGEN);
        long light = rows.tasks(PipelineRowObserver.LIGHT);
        long writes = module.guard().counters().attemptsAt(WritePath.BLOCK_WRITE);
        KernelReadings.add(lines, "pipeline.row.cls01", worldgen);
        KernelReadings.add(lines, "pipeline.row.cls01_ms",
            KernelReadings.format(rows.taskNanos(PipelineRowObserver.WORLDGEN) / 1_000_000.0));
        KernelReadings.add(lines, "pipeline.row.cls03", light);
        KernelReadings.add(lines, "pipeline.row.cls03_ms",
            KernelReadings.format(rows.taskNanos(PipelineRowObserver.LIGHT) / 1_000_000.0));
        KernelReadings.add(lines, "pipeline.row.cls02", writes);
        KernelReadings.add(lines, "pipeline.row.widened_total", worldgen + light + writes);
    }

    /** The per tick digest of the chunk pipeline, one row per (tick, world, probe). The window is
     * off unless a process declares one, so a run that declares nothing exports the shape of the
     * face and no row. Every value below is a count or the exact bits of one, never a duration: a
     * digest that folded a schedule would differ between two runs of one scenario. */
    static void tickDigest(List<String> lines, KernelModule module) {
        TickDigestObserver digest = module.tickDigest();
        KernelReadings.add(lines, "digest.observation_only", 1);
        KernelReadings.add(lines, "digest.armed", digest.armed() ? 1 : 0);
        KernelReadings.add(lines, "digest.window_ticks", digest.windowTicks());
        KernelReadings.add(lines, "digest.tap_installed", PrtsPipelineRows.ownerTapInstalled() ? 1 : 0);
        KernelReadings.add(lines, "digest.probes", TickDigestObserver.PROBES.length);
        KernelReadings.add(lines, "digest.probe_names", String.join(",", TickDigestObserver.PROBES));
        KernelReadings.add(lines, "digest.worlds", digest.worlds().size());
        KernelReadings.add(lines, "digest.worlds_list", digest.worlds().isEmpty() ? "none"
            : String.join(",", digest.worlds()));
        KernelReadings.add(lines, "digest.ticks", digest.ticks());
        KernelReadings.add(lines, "digest.ticks_folded", digest.foldedTicks());
        KernelReadings.add(lines, "digest.rows", digest.rowsFolded());
        KernelReadings.add(lines, "digest.placed_mailboxes", digest.placedMailboxes());
        KernelReadings.add(lines, "digest.unplaced_rows", digest.unplacedRows());
        KernelReadings.add(lines, "digest.other_mailbox_rows", digest.otherMailboxRows());
        KernelReadings.add(lines, "digest.dropped_ticks", digest.droppedTicks());
        KernelReadings.add(lines, "digest.deviated_rows", digest.deviatedRows());
        KernelReadings.add(lines, "digest.first_tick", digest.firstTick());
        KernelReadings.add(lines, "digest.last_tick", digest.lastTick());
        KernelReadings.add(lines, "digest.dump_begin", 1);
        for (TickDigestObserver.Row row : digest.rows()) {
            lines.add("digest.row=" + row.tick() + "|" + row.world() + "|" + row.probe() + "|"
                + row.regionId() + "|" + row.probeIndex() + "|" + row.entitySeq() + "|"
                + bits(row.rows()) + "|" + bits(row.rounds()) + "|" + bits(row.rowsTotal()) + "|"
                + bits(row.roundsTotal()) + "|" + bits(row.ticksActive()) + "|"
                + bits(row.tickFirst()) + "|" + bits(row.rowsPeak()) + "|" + bits(row.seen()) + "|0|"
                + row.tick() + "|" + row.probeIndex() + "|" + Long.toHexString(row.value()) + "|"
                + row.algorithmId() + "|" + Long.toHexString(row.headerDigest()) + "|"
                + Long.toHexString(row.rowDigest()));
        }
        KernelReadings.add(lines, "digest.dump_end", 1);
    }


    /** The per tick arrival face of the chunk pipeline and the write path, one row per (tick,
     * world). It is folded for the span the tick digest is armed for and exports the shape of the
     * face plus no row while no window is declared. Every value is a count of what arrived during
     * that tick, so two runs can be asked which ticks they were handed the same arrival on. */
    static void arrivalDigest(List<String> lines, KernelModule module) {
        ArrivalDigestObserver arrival = module.arrivalDigest();
        KernelReadings.add(lines, "arrival.observation_only", 1);
        KernelReadings.add(lines, "arrival.armed", arrival.armed() ? 1 : 0);
        KernelReadings.add(lines, "arrival.window_ticks", arrival.windowTicks());
        KernelReadings.add(lines, "arrival.probe", ArrivalDigestObserver.PROBE);
        KernelReadings.add(lines, "arrival.ticks", arrival.ticks());
        KernelReadings.add(lines, "arrival.rows", arrival.rowsFolded());
        KernelReadings.add(lines, "arrival.worlds", arrival.worlds().size());
        KernelReadings.add(lines, "arrival.worlds_list", arrival.worlds().isEmpty() ? "none"
            : String.join(",", arrival.worlds()));
        KernelReadings.add(lines, "arrival.first_tick", arrival.firstTick());
        KernelReadings.add(lines, "arrival.last_tick", arrival.lastTick());
        KernelReadings.add(lines, "arrival.placed_levels", arrival.placedLevels());
        KernelReadings.add(lines, "arrival.writes_total", arrival.writesTotal());
        KernelReadings.add(lines, "arrival.unplaced_writes", arrival.unplacedWrites());
        KernelReadings.add(lines, "arrival.dump_begin", 1);
        for (ArrivalDigestObserver.Row row : arrival.rows()) {
            lines.add("arrival.row=" + row.tick() + "|" + row.world() + "|"
                + ArrivalDigestObserver.PROBE + "|" + "arrival" + "|0|" + row.requests() + "|"
                + bits(row.requests()) + "|" + bits(row.satisfied()) + "|" + bits(row.missed()) + "|"
                + bits(row.blocking()) + "|" + bits(row.futuresTaken()) + "|"
                + bits(row.futuresCompleted()) + "|" + bits(row.inFlight()) + "|"
                + bits(row.writes()) + "|0|" + row.tick() + "|0|" + Long.toHexString(row.value())
                + "|" + row.algorithmId() + "|" + Long.toHexString(row.headerDigest()) + "|"
                + Long.toHexString(row.rowDigest()));
        }
        KernelReadings.add(lines, "arrival.dump_end", 1);
    }

    /** The exact bits of one digest value, so a reader on the other side of an export can rebuild
     *  the double the fold used instead of the six digits a decimal form would keep. */
    private static String bits(long value) {
        return Long.toHexString(Double.doubleToRawLongBits(value));
    }

    /** The world-set readiness rows, emitted only while the opt-in instance switch is on. */
}
