/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.observe;

import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.support.PrtsChunkFlow;
import io.izzel.arclight.common.prts.support.PrtsLoadWatcher;
import java.util.List;

/** Load-thread observation, fallback, stall attribution, and chunk demand formatters for KernelReadings. */
final class KernelStallLoadReadings {

    private KernelStallLoadReadings() {
    }

    static void loadObservation(List<String> lines, KernelModule module) {
        LoadThreadObserver watcher = module.loadThread();
        double interval = LoadThreadObserver.SAMPLE_INTERVAL_MILLIS;
        KernelReadings.add(lines, "load.observation_only", 1);
        KernelReadings.add(lines, "load.probe_installed", PrtsLoadWatcher.installed() ? 1 : 0);
        KernelReadings.add(lines, "load.sampler_running", watcher.installed() ? 1 : 0);
        KernelReadings.add(lines, "load.sampler_interval_ms", KernelReadings.format(interval));
        KernelReadings.add(lines, "wait.park.thread", KernelReadings.safe(watcher.threadName()));
        KernelReadings.add(lines, "wait.park.samples", watcher.samples());
        KernelReadings.add(lines, "wait.park.frames", watcher.parkFrames());
        KernelReadings.add(lines, "wait.park.ms", KernelReadings.format(watcher.parkFrames() * interval));
        KernelReadings.add(lines, "wait.park.in_tick_frames", watcher.parkInTickFrames());
        KernelReadings.add(lines, "wait.park.in_tick_ms", KernelReadings.ms(watcher.parkInTickNanos()));
        KernelReadings.add(lines, "wait.park.between_tick_frames", watcher.parkBetweenTickFrames());
        KernelReadings.add(lines, "wait.park.between_tick_ms", KernelReadings.ms(watcher.parkBetweenTickNanos()));
        KernelReadings.add(lines, "wait.park.startup_frames", watcher.parkStartupFrames());
        KernelReadings.add(lines, "wait.park.startup_ms", KernelReadings.ms(watcher.parkStartupNanos()));
        KernelReadings.add(lines, "wait.park.episodes", watcher.episodes());
        KernelReadings.add(lines, "wait.park.max_episode_ms", KernelReadings.ms(watcher.maxEpisodeNanos()));
        KernelReadings.add(lines, "wait.dep.frames", watcher.dependencyFrames());
        KernelReadings.add(lines, "wait.dep.ms", KernelReadings.format(watcher.dependencyFrames() * interval));
        KernelReadings.add(lines, "wait.queue.frames", watcher.queueFrames());
        KernelReadings.add(lines, "wait.queue.ms", KernelReadings.format(watcher.queueFrames() * interval));
        KernelReadings.add(lines, "wait.lock.frames", watcher.lockFrames());
        KernelReadings.add(lines, "wait.lock.ms", KernelReadings.format(watcher.lockFrames() * interval));
        KernelReadings.add(lines, "wait.other.frames", watcher.otherFrames());
        KernelReadings.add(lines, "wait.other.ms", KernelReadings.format(watcher.otherFrames() * interval));
        KernelReadings.add(lines, "wait.axis.classify", "stack-signature");
        KernelReadings.add(lines, "stall.threshold_ms", KernelReadings.ms(LoadThreadObserver.STALL_TICK_NANOS));
        KernelReadings.add(lines, "stall.windows", watcher.stallWindows());
        KernelReadings.add(lines, "stall.ticks", watcher.stallTicks());
        KernelReadings.add(lines, "stall.ms", KernelReadings.ms(watcher.stallNanos()));
        KernelReadings.add(lines, "stall.max_ms", KernelReadings.ms(watcher.stallMaxNanos()));
        KernelReadings.add(lines, "stall.frames", watcher.stallFrames());
        KernelReadings.add(lines, "stall.entered_tick", watcher.stallEnteredTick());
        KernelReadings.add(lines, "stall.in_window", watcher.stallInWindow() ? 1 : 0);
        KernelReadings.add(lines, "tick.count", watcher.tickCount());
        KernelReadings.add(lines, "tick.body_ms", KernelReadings.ms(watcher.tickBodyNanos()));
        KernelReadings.add(lines, "tick.cpu_ms", KernelReadings.ms(watcher.tickCpuNanos()));
        KernelReadings.add(lines, "tick.park_ms", KernelReadings.ms(watcher.tickParkNanos()));
        KernelReadings.add(lines, "tick.between_ms", KernelReadings.ms(watcher.tickBetweenNanos()));
        KernelReadings.add(lines, "tick.period_ms", KernelReadings.ms(watcher.tickPeriodNanos()));
        KernelReadings.add(lines, "tick.period_cpu_ms", KernelReadings.ms(watcher.tickPeriodCpuNanos()));
        KernelReadings.add(lines, "tick.unaccounted_ms", KernelReadings.ms(watcher.tickUnaccountedNanos()));
        KernelReadings.add(lines, "tick.period_ms_last", KernelReadings.ms(watcher.lastPeriodWallNanos()));
        KernelReadings.add(lines, "tick.unaccounted_ms_last", KernelReadings.ms(watcher.lastUnaccountedNanos()));
        KernelReadings.add(lines, "tick.cpu_supported", watcher.cpuSupported() ? 1 : 0);
        KernelReadings.add(lines, "tick.body_ms_last", KernelReadings.ms(watcher.lastBodyWallNanos()));
        KernelReadings.add(lines, "tick.cpu_ms_last", KernelReadings.ms(Math.max(0L, watcher.lastBodyCpuNanos())));
        KernelReadings.add(lines, "tick.park_ms_last", KernelReadings.ms(watcher.lastBodyParkNanos()));
        KernelReadings.add(lines, "tick.between_ms_last", KernelReadings.ms(watcher.lastBetweenNanos()));
        KernelReadings.add(lines, "gc.collections", watcher.gcCollections());
        KernelReadings.add(lines, "gc.time_ms", watcher.gcMillis());
        KernelReadings.add(lines, "stall.busy.threshold_ms", KernelReadings.ms(LoadThreadObserver.STALL_TICK_NANOS));
        KernelReadings.add(lines, "stall.busy.park_share_max_pct", LoadThreadObserver.BUSY_PARK_SHARE_PERCENT);
        KernelReadings.add(lines, "stall.busy.windows", watcher.busyWindows());
        KernelReadings.add(lines, "stall.busy.ticks", watcher.busyTicks());
        KernelReadings.add(lines, "stall.busy.ms", KernelReadings.ms(watcher.busyNanos()));
        KernelReadings.add(lines, "stall.busy.cpu_ms", KernelReadings.ms(watcher.busyCpuNanos()));
        KernelReadings.add(lines, "stall.busy.park_ms", KernelReadings.ms(watcher.busyParkNanos()));
        KernelReadings.add(lines, "stall.busy.offcpu_ms", KernelReadings.ms(Math.max(0L,
            watcher.busyNanos() - watcher.busyCpuNanos() - watcher.busyParkNanos())));
        KernelReadings.add(lines, "stall.busy.max_ms", KernelReadings.ms(watcher.busyMaxNanos()));
        KernelReadings.add(lines, "stall.busy.entered_tick", watcher.busyEnteredTick());
        KernelReadings.add(lines, "stall.busy.in_window", watcher.busyInWindow() ? 1 : 0);
        KernelReadings.add(lines, "stall.relation", "park-defined-stall-keys;" + "busy-adds-tick-bodies-over-the-bound"
            + "-whose-parked-share-is-below-" + LoadThreadObserver.BUSY_PARK_SHARE_PERCENT + "-pct");
        KernelReadings.add(lines, "stall.watchdog.after_ms", KernelReadings.ms(LoadThreadObserver.WATCHDOG_AFTER_NANOS));
        KernelReadings.add(lines, "stall.watchdog.every_ms", KernelReadings.ms(LoadThreadObserver.WATCHDOG_EVERY_NANOS));
        KernelReadings.add(lines, "stall.watchdog.samples", watcher.watchdogSamples());
        KernelReadings.add(lines, "stall.watchdog.top", KernelReadings.safe(watcher.watchdogTop()));
        KernelReadings.add(lines, "stall.watchdog.body_ms", KernelReadings.ms(watcher.watchdogBodyNanos()));
        List<LoadThreadObserver.Watchdog> watchdogSamples = watcher.watchdogs();
        for (int index = 0; index < watchdogSamples.size(); index++) {
            LoadThreadObserver.Watchdog sample = watchdogSamples.get(index);
            KernelReadings.add(lines, "stall.watchdog." + index + ".body_ms", KernelReadings.ms(sample.bodyNanos()));
            KernelReadings.add(lines, "stall.watchdog." + index + ".top", KernelReadings.safe(sample.top()));
        }
        KernelReadings.add(lines, "startup.first_tick_seen", watcher.firstTickSeen() ? 1 : 0);
        KernelReadings.add(lines, "startup.ms", watcher.firstTickSeen()
            ? KernelReadings.ms(watcher.firstTickNanos() - watcher.startedAtNanos()) : "0.000");
        KernelReadings.add(lines, "startup.stalled", watcher.startupStalled() ? 1 : 0);
        long workerSamples = watcher.workerSamples();
        KernelReadings.add(lines, "worker.samples", workerSamples);
        KernelReadings.add(lines, "worker.busy_frames", watcher.workerBusyFrames());
        KernelReadings.add(lines, "worker.busy_pct", workerSamples == 0L ? "0.000"
            : KernelReadings.format(watcher.workerBusyFrames() * 100.0 / workerSamples));
        KernelReadings.add(lines, "worker.threads", watcher.workerThreads());
        KernelReadings.add(lines, "worker.threads_peak", watcher.workerThreadsPeak());
        KernelReadings.add(lines, "worker.name_filter", "Worker");
        ChunkFlowObserver flow = module.chunkFlow();
        KernelReadings.add(lines, "chunk.flow.installed", PrtsChunkFlow.installed() ? 1 : 0);
        KernelReadings.add(lines, "chunk.flow.submitted", flow.submitted());
        KernelReadings.add(lines, "chunk.flow.completed", flow.completed());
        KernelReadings.add(lines, "chunk.flow.submitted_per_s", KernelReadings.format(flow.submittedPerSecond()));
        KernelReadings.add(lines, "chunk.flow.completed_per_s", KernelReadings.format(flow.completedPerSecond()));
        KernelReadings.add(lines, "chunk.flow.depth", flow.depth());
        KernelReadings.add(lines, "chunk.flow.depth_peak", flow.depthPeak());
        KernelReadings.add(lines, "chunk.flow.observed_ms", KernelReadings.ms(flow.observedNanos()));
        KernelReadings.add(lines, "chunk.flow.mailboxes", KernelReadings.join(flow.mailboxes()));
        for (String mailbox : flow.mailboxes()) {
            String prefix = "chunk.flow.mailbox." + flow.key(mailbox) + ".";
            KernelReadings.add(lines, prefix + "submitted", flow.submitted(mailbox));
            KernelReadings.add(lines, prefix + "completed", flow.completed(mailbox));
            KernelReadings.add(lines, prefix + "depth", flow.depth(mailbox));
            KernelReadings.add(lines, prefix + "depth_peak", flow.depthPeak(mailbox));
        }
        SaveIdentityObserver save = module.saveIdentity();
        KernelReadings.add(lines, "save.identity_installed", save.installed() ? 1 : 0);
        List<SaveIdentityObserver.World> worlds = save.worlds();
        KernelReadings.add(lines, "save.worlds", worlds.size());
        KernelReadings.add(lines, "save.level_dat_md5", save.levelDatMd5());
        KernelReadings.add(lines, "save.manifest_hash", save.manifestHash());
        KernelReadings.add(lines, "save.manifest_files", save.manifestFiles());
        KernelReadings.add(lines, "save.manifest_bytes", save.manifestBytes());
        KernelReadings.add(lines, "save.manifest_cached", save.manifestTaken() ? 1 : 0);
        for (SaveIdentityObserver.World world : worlds) {
            String prefix = "save.world." + KernelReadings.safe(world.id()) + ".";
            KernelReadings.add(lines, prefix + "id", KernelReadings.safe(world.id()));
            KernelReadings.add(lines, prefix + "region_id", KernelReadings.safe(world.regionId()));
            KernelReadings.add(lines, prefix + "players", world.players());
            KernelReadings.add(lines, prefix + "loaded_chunks", world.loadedChunks());
        }
        fallback(lines, module);
    }

    /** The counters that mean work did not reach its destination: an unbound, dropped or abandoned
     * payload, a lost passthrough slot, a refused plan and a dropped commit. The total is a sum of
     * those counters and not a verdict on any of them. */
    static void fallback(List<String> lines, KernelModule module) {
        long unbound = module.guard().payloads().unboundCount();
        long dropped = module.guard().payloads().droppedCount();
        long abandoned = module.guard().payloads().abandonedCount();
        long lost = module.passthrough().reading().lost();
        long planFailures = module.plans().failures();
        long commitDropped = module.commits().dropped();
        KernelReadings.add(lines, "fallback.observation_only", 1);
        KernelReadings.add(lines, "fallback.payload_unbound", unbound);
        KernelReadings.add(lines, "fallback.payload_dropped", dropped);
        KernelReadings.add(lines, "fallback.payload_abandoned", abandoned);
        KernelReadings.add(lines, "fallback.passthrough_lost", lost);
        KernelReadings.add(lines, "fallback.plan_failures", planFailures);
        KernelReadings.add(lines, "fallback.commit_dropped", commitDropped);
        KernelReadings.add(lines, "fallback.total", unbound + dropped + abandoned + lost + planFailures
            + commitDropped);
    }

    /** The per-instance attribution of the two tick faces: what the time inside a block entity tick
     * and inside a non-passenger entity row went to, by type, by mod and by colony, with the identity
     * of the costliest instance of each type and the record of every busy stall that was closed. Every
     * field is an observation request; no gate, verdict or release reads one. */
    static void stallAttribution(List<String> lines, KernelModule module) {
        StallAttributionObserver attribution = module.attribution();
        KernelReadings.add(lines, "attrib.observation_only", 1);
        KernelReadings.add(lines, "attrib.installed", attribution.installed() ? 1 : 0);
        KernelReadings.add(lines, "attrib.mod_source", attribution.modSource());
        KernelReadings.add(lines, "attrib.colony_api", attribution.colonyAvailable() ? 1 : 0);
        KernelReadings.add(lines, "attrib.cpu_supported", module.loadThread().cpuSupported() ? 1 : 0);
        KernelReadings.add(lines, "attrib.long_tick_ms", KernelReadings.ms(StallAttributionObserver.LONG_TICK_NANOS));
        KernelReadings.add(lines, "attrib.live_dump_after_ms", KernelReadings.ms(StallAttributionObserver.LIVE_DUMP_AFTER_NANOS));
        KernelReadings.add(lines, "attrib.live_dumps", attribution.liveDumps());
        KernelReadings.add(lines, "attrib.instances_capped", attribution.instancesCapped() ? 1 : 0);
        KernelReadings.add(lines, "attrib.top_types", StallAttributionObserver.TYPE_TOP);
        KernelReadings.add(lines, "attrib.unit", "milliseconds-wall-clock;cpu-is-thread-cpu-time");
        long tickBody = module.loadThread().tickBodyNanos();
        KernelReadings.add(lines, "be.segment_per_body", KernelReadings.format(tickBody <= 0L ? 0.0
            : attribution.segmentWall(true) / (double) tickBody));
        beFace(lines, attribution);
        entityFace(lines, attribution);
        KernelReadings.add(lines, "stall.busy.episodes", attribution.episodeCount());
        StallAttributionObserver.Episode open = attribution.openEpisode();
        KernelReadings.add(lines, "stall.busy.open", open == null ? 0 : 1);
        if (open != null) {
            episodeKeys(lines, "stall.busy.open.", open);
        }
        List<StallAttributionObserver.Episode> episodes = attribution.episodes();
        for (int index = 0; index < episodes.size(); index++) {
            episodeKeys(lines, "stall.busy.episode." + index + ".", episodes.get(index));
        }
        List<StallAttributionObserver.LongTick> longTicks = attribution.longTicks();
        KernelReadings.add(lines, "tick.long_kept", longTicks.size());
        for (int index = 0; index < longTicks.size(); index++) {
            StallAttributionObserver.LongTick tick = longTicks.get(index);
            String prefix = "tick.long." + index + ".";
            KernelReadings.add(lines, prefix + "face", tick.blockEntity() ? "block-entity" : "entity");
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(tick.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(Math.max(0L, tick.cpuNanos())));
            KernelReadings.add(lines, prefix + "type", KernelReadings.safe(tick.type()));
            KernelReadings.add(lines, prefix + "mod", KernelReadings.safe(tick.mod()));
            KernelReadings.add(lines, prefix + "colony", KernelReadings.safe(tick.colony()));
            KernelReadings.add(lines, prefix + "label", KernelReadings.safe(tick.label()));
            KernelReadings.add(lines, prefix + "top", KernelReadings.safe(tick.top()));
        }
    }

    private static void episodeKeys(List<String> lines, String prefix,
                                    StallAttributionObserver.Episode episode) {
        KernelReadings.add(lines, prefix + "tick", episode.tick());
        KernelReadings.add(lines, prefix + "wall_ms", KernelReadings.ms(episode.wallNanos()));
        KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(episode.cpuNanos()));
        KernelReadings.add(lines, prefix + "park_ms", KernelReadings.ms(episode.parkNanos()));
        KernelReadings.add(lines, prefix + "offcpu_ms", KernelReadings.ms(Math.max(0L,
            episode.wallNanos() - episode.cpuNanos() - episode.parkNanos())));
        KernelReadings.add(lines, prefix + "blockentity_ms", KernelReadings.ms(episode.blockEntityNanos()));
        KernelReadings.add(lines, prefix + "blockentity_cpu_ms", KernelReadings.ms(episode.blockEntityCpuNanos()));
        KernelReadings.add(lines, prefix + "entity_ms", KernelReadings.ms(episode.entityNanos()));
        KernelReadings.add(lines, prefix + "entity_cpu_ms", KernelReadings.ms(episode.entityCpuNanos()));
        KernelReadings.add(lines, prefix + "gc_collections", episode.gcCollections());
        KernelReadings.add(lines, prefix + "gc_ms", episode.gcMillis());
        KernelReadings.add(lines, prefix + "live_dumps", episode.liveDumps());
        KernelReadings.add(lines, prefix + "top_types", KernelReadings.safe(joinTop(episode.topTypes())));
        KernelReadings.add(lines, prefix + "top_mods", KernelReadings.safe(joinTop(episode.topMods())));
        KernelReadings.add(lines, prefix + "top_colonies", KernelReadings.safe(joinTop(episode.topColonies())));
    }

    private static void beFace(List<String> lines, StallAttributionObserver attribution) {
        KernelReadings.add(lines, "be.segment_ms", KernelReadings.ms(attribution.segmentWall(true)));
        KernelReadings.add(lines, "be.total_ms", KernelReadings.ms(attribution.totalWall(true)));
        KernelReadings.add(lines, "be.total_cpu_ms", KernelReadings.ms(attribution.totalCpu(true)));
        KernelReadings.add(lines, "be.ticks", attribution.totalTicks(true));
        KernelReadings.add(lines, "be.types", attribution.typeCount(true));
        KernelReadings.add(lines, "be.instances", attribution.totalInstances(true));
        KernelReadings.add(lines, "be.unattributed_ms", KernelReadings.ms(Math.max(0L,
            attribution.segmentWall(true) - attribution.totalWall(true))));
        KernelReadings.add(lines, "be.offcpu_ms", KernelReadings.ms(Math.max(0L,
            attribution.totalWall(true) - attribution.totalCpu(true))));
        for (StallAttributionObserver.Row row : attribution.types(true,
            StallAttributionObserver.TYPE_TOP)) {
            String prefix = "be.type." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(row.cpuNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
            KernelReadings.add(lines, prefix + "instances", row.instances());
            KernelReadings.add(lines, prefix + "max_instance_ms", KernelReadings.ms(row.maxInstanceNanos()));
            KernelReadings.add(lines, prefix + "worst", KernelReadings.safe(row.worst()));
        }
        for (StallAttributionObserver.Row row : attribution.mods(true)) {
            String prefix = "be.mod." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(row.cpuNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
        }
        for (StallAttributionObserver.Row row : attribution.colonies(true)) {
            String prefix = "be.colony." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
        }
        rowFace(lines, attribution);
    }

    /** The block entity rows classified against the batch predicate: how many of the rows one tick
     *  saw are inside a legal batch boundary, and which class keeps the others out. The four classes
     *  and the pending rows add up to the rows the face counted, so the widened share of the block
     *  entity rows is a reading a batch could carry and not a claim that any row was carried. */
    private static void rowFace(List<String> lines, StallAttributionObserver attribution) {
        KernelReadings.add(lines, "be.row.observation_only", 1);
        KernelReadings.add(lines, "be.row.batch_floor", StallAttributionObserver.ROW_BATCH_FLOOR);
        KernelReadings.add(lines, "be.row.widened_total", attribution.rowWidened());
        KernelReadings.add(lines, "be.row.singleton_total", attribution.rowSingleton());
        KernelReadings.add(lines, "be.row.structure_third_total", attribution.rowStructureThird());
        KernelReadings.add(lines, "be.row.no_region_total", attribution.rowRegionless());
        KernelReadings.add(lines, "be.row.host_total", attribution.rowHost());
        KernelReadings.add(lines, "be.row.buckets", attribution.rowBuckets());
        KernelReadings.add(lines, "be.row.batch_buckets", attribution.rowBatchBuckets());
        KernelReadings.add(lines, "be.row.ticks", attribution.rowTicks());
        KernelReadings.add(lines, "be.row.pending", attribution.rowPending());
        KernelReadings.add(lines, "be.row.structure_third_types",
            KernelReadings.join(StallAttributionObserver.STRUCTURE_THIRD_TYPES));
    }

    private static void entityFace(List<String> lines, StallAttributionObserver attribution) {
        KernelReadings.add(lines, "ent.total_ms", KernelReadings.ms(attribution.totalWall(false)));
        KernelReadings.add(lines, "ent.total_cpu_ms", KernelReadings.ms(attribution.totalCpu(false)));
        KernelReadings.add(lines, "ent.ticks", attribution.totalTicks(false));
        KernelReadings.add(lines, "ent.classes", attribution.typeCount(false));
        KernelReadings.add(lines, "ent.instances", attribution.totalInstances(false));
        KernelReadings.add(lines, "ent.offcpu_ms", KernelReadings.ms(Math.max(0L,
            attribution.totalWall(false) - attribution.totalCpu(false))));
        for (StallAttributionObserver.Row row : attribution.types(false,
            StallAttributionObserver.TYPE_TOP)) {
            String prefix = "ent.type." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(row.cpuNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
            KernelReadings.add(lines, prefix + "instances", row.instances());
            KernelReadings.add(lines, prefix + "max_instance_ms", KernelReadings.ms(row.maxInstanceNanos()));
            KernelReadings.add(lines, prefix + "worst", KernelReadings.safe(row.worst()));
        }
        for (StallAttributionObserver.Row row : attribution.mods(false)) {
            String prefix = "ent.mod." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(row.cpuNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
        }
        for (StallAttributionObserver.Row row : attribution.colonies(false)) {
            String prefix = "ent.colony." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(row.wallNanos()));
            KernelReadings.add(lines, prefix + "ticks", row.ticks());
        }
    }

    /** The demand side of the chunk cache: how many asks it was given, how many were answered with a
     * chunk at the wanted status, how many futures are outstanding, and the long asks with the stack
     * they were taken at. The outstanding futures are the queue depth of this face. Observation only. */
    static void chunkDemand(List<String> lines, KernelModule module) {
        ChunkDemandObserver demand = module.chunkDemand();
        long observedNanos = demand.observedNanos();
        double seconds = observedNanos / 1_000_000_000.0;
        KernelReadings.add(lines, "demand.observation_only", 1);
        KernelReadings.add(lines, "demand.installed", demand.installed() ? 1 : 0);
        KernelReadings.add(lines, "demand.install_thread", KernelReadings.safe(demand.mainThreadName()));
        KernelReadings.add(lines, "demand.observed_ms", KernelReadings.ms(observedNanos));
        KernelReadings.add(lines, "demand.requests", demand.requests());
        KernelReadings.add(lines, "demand.satisfied", demand.satisfied());
        KernelReadings.add(lines, "demand.missed", demand.missed());
        KernelReadings.add(lines, "demand.requests_per_s", KernelReadings.format(seconds <= 0.0 ? 0.0
            : demand.requests() / seconds));
        KernelReadings.add(lines, "demand.satisfied_per_s", KernelReadings.format(seconds <= 0.0 ? 0.0
            : demand.satisfied() / seconds));
        KernelReadings.add(lines, "demand.blocking_requests", demand.blockingRequests());
        KernelReadings.add(lines, "demand.blocking_ms", KernelReadings.ms(demand.blockingNanos()));
        KernelReadings.add(lines, "demand.blocking_max_ms", KernelReadings.ms(demand.blockingMaxNanos()));
        KernelReadings.add(lines, "demand.long_bound_ms", KernelReadings.ms(ChunkDemandObserver.LONG_DEMAND_NANOS));
        KernelReadings.add(lines, "demand.futures_taken", demand.futuresTaken());
        KernelReadings.add(lines, "demand.futures_completed", demand.futuresCompleted());
        KernelReadings.add(lines, "demand.futures_satisfied", demand.futuresSatisfied());
        KernelReadings.add(lines, "demand.futures_failed", demand.futuresFailed());
        KernelReadings.add(lines, "demand.futures_in_flight", demand.futuresInFlight());
        KernelReadings.add(lines, "demand.futures_peak", demand.futuresPeak());
        KernelReadings.add(lines, "demand.futures_gap", demand.futuresTaken() - demand.futuresCompleted());
        KernelReadings.add(lines, "demand.futures_ms", KernelReadings.ms(demand.futuresNanos()));
        KernelReadings.add(lines, "demand.futures_max_ms", KernelReadings.ms(demand.futuresMaxNanos()));
        for (ChunkDemandObserver.WorldRow row : demand.worldRows()) {
            String prefix = "demand.world." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "requests", row.requests());
            KernelReadings.add(lines, prefix + "satisfied", row.satisfied());
            KernelReadings.add(lines, prefix + "missed", row.missed());
            KernelReadings.add(lines, prefix + "blocking_requests", row.blockingRequests());
            KernelReadings.add(lines, prefix + "blocking_ms", KernelReadings.ms(row.blockingNanos()));
            KernelReadings.add(lines, prefix + "futures", row.futures());
            KernelReadings.add(lines, prefix + "futures_completed", row.futuresCompleted());
            KernelReadings.add(lines, prefix + "futures_satisfied", row.futuresSatisfied());
        }
        for (ChunkDemandObserver.StatusRow row : demand.statusRows()) {
            String prefix = "demand.status." + KernelReadings.safe(row.key()) + ".";
            KernelReadings.add(lines, prefix + "requests", row.requests());
            KernelReadings.add(lines, prefix + "satisfied", row.satisfied());
        }
        List<ChunkDemandObserver.LongCall> calls = demand.longCalls();
        KernelReadings.add(lines, "demand.long_kept", calls.size());
        for (int index = 0; index < calls.size(); index++) {
            ChunkDemandObserver.LongCall call = calls.get(index);
            String prefix = "demand.long." + index + ".";
            KernelReadings.add(lines, prefix + "ms", KernelReadings.ms(call.wallNanos()));
            KernelReadings.add(lines, prefix + "cpu_ms", KernelReadings.ms(Math.max(0L, call.cpuNanos())));
            KernelReadings.add(lines, prefix + "world", KernelReadings.safe(call.worldId()));
            KernelReadings.add(lines, prefix + "status", KernelReadings.safe(call.status()));
            KernelReadings.add(lines, prefix + "blocking", call.blocking() ? 1 : 0);
            KernelReadings.add(lines, prefix + "thread", KernelReadings.safe(call.thread()));
            KernelReadings.add(lines, prefix + "top", KernelReadings.safe(call.top()));
        }
    }

    private static String joinTop(List<StallAttributionObserver.Row> rows) {
        if (rows.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (StallAttributionObserver.Row row : rows) {
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(row.key()).append(':').append(row.wallNanos() / 1_000_000L);
        }
        return builder.toString();
    }
}
