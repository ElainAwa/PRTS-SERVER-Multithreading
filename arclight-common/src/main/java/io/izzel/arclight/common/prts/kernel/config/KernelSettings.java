/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.config;

import io.izzel.arclight.common.prts.PrtsSwitches;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;

/** Settings of the kernel scaffolding layer; the names and their defaults live in the configuration layer. */
public final class KernelSettings {

    public static final String CATEGORY = PrtsConfigManager.KERNEL;

    /** Turns the write decision point into a refusing one for unregistered writers; off. */
    public static final String ENFORCE_UNREGISTERED_WRITES = "enforce-unregistered-writes";

    /** Emits periodic kernel evidence and stall-attribution logs to the console; off by default. */
    public static final String DIAGNOSTICS_LOGGING = "diagnostics-logging";

    /** Enables phase B/C third-party mod compatibility lanes and L1.5 topology waves; off by default. */
    public static final String MOD_PARALLEL = "mod-parallel";

    /** Enables safe-point 128x128 sector tick slicing under overload; off by default to preserve exact mod timers. */
    public static final String REGION_BUDGET_SLICING = "region-budget-slicing";

    /** Global tick MSPT threshold (ms) to engage region budget slicing; default 45, range 25..100. */
    public static final String REGION_BUDGET_TRIGGER_MS = "region-budget-trigger-ms";

    /** Per-domain sector time-slice budget (ms) under overload; default 16, range 6..40. */
    public static final String REGION_BUDGET_SLICE_MS = "region-budget-slice-ms";

    /** Single island/sector cost threshold (ms) before offender cooldown; default 15, range 8..50. */
    public static final String REGION_BUDGET_OFFENDER_MS = "region-budget-offender-ms";

    public static final String SELF_TIMERS = "self-timers";

    public static final String SHARE_TABLE = "share-table";

    public static final String WAIT_REGISTRY = "wait-registry";

    public static final String WRITE_PATH_GUARD = "write-path-guard";

    /** Walks the intent channel and applies what it reaches; off, so nothing is consumed. */
    public static final String COMMIT_INTENTS = "commit-intents";

    /** Hands an undeclared write to the intent channel instead of only recording it; off. */
    public static final String ROUTE_UNREGISTERED_WRITES = "route-unregistered-writes";

    /** Length of one self-metering window, in seconds; never shorter than ten minutes. */
    public static final String SELF_WINDOW_SECONDS = "self-window-seconds";

    /** Leading part of a window that is published as warm-up and excluded from verdicts. */
    public static final String SELF_WARMUP_SECONDS = "self-warmup-seconds";

    /** Time one tick may spend in total, before the host overhead and the reserve. */
    public static final String E_BUDGET_MS = "e-budget-ms";

    /** Fair share one world receives per tick, split over the class rows. */
    public static final String WORLD_SHARE_MS = "world-share-ms";

    /** Single-column pool only the two reserved entries may draw from. */
    public static final String RESERVE_MS = "reserve-ms";

    /** Fixed part of the budget the classes may never borrow. */
    public static final String HOST_OVERHEAD_MS = "host-overhead-ms";

    /** Depth at which one world's intent shard refuses instead of queueing. */
    public static final String INTENT_QUEUE_CAP = "intent-queue-cap";

    /** How many intents one tick's commit walk may reach. */
    public static final String COMMIT_BUDGET = "commit-budget";

    /** Upper bound of one wait, in milliseconds. */
    public static final String WAIT_BOUND_MS = "wait-bound-ms";

    /** Answers a wait no row covers with a refusal code; off, such a wait is only counted. */
    public static final String REFUSE_UNREGISTERED_WAITS = "refuse-unregistered-waits";

    /** Lets a rung of the resource ladder execute its action; off, a rung that was reached only
     * publishes its counters. */
    public static final String DEGRADE_ACTIONS = "degrade-actions";

    /** Run of clean ticks a rung needs before it may return; a declared value, not a measured one. */
    public static final String DEGRADE_ROLLBACK_TICKS = "degrade-rollback-ticks";

    /** Read-only entity count above which the scale readout counts an over-budget tick; it does
     * not change scheduling, shares or degradation. */
    public static final String SCALE_ENTITY_BUDGET = "scale-entity-budget";

    /** Read-only entity quota, in milliseconds of entity wall time per segment second; it does not
     * change scheduling, shares or degradation. */
    public static final String QUOTA_ENTITY_MS = "quota-entity-ms";

    /** Read-only machine quota, in milliseconds of neighbour-update wall time per segment second.
     * It is the MACHINE family's own limit, read by the machine window alone; the global tick
     * budget is a different quantity and cannot stand in for it. */
    public static final String QUOTA_MACHINE_MS = "quota-machine-ms";

    /** Lets a rung of the wait ladder execute its action; off, a rung that was reached only
     * publishes its counters. */
    public static final String WAIT_ACTIONS = "wait-actions";

    /** Run of clean ticks a wait rung needs before it may return, next to its progress signal
     * having to move again; a declared value, not a measured one. */
    public static final String WAIT_ROLLBACK_TICKS = "wait-rollback-ticks";

    /** Number of retries one attempt carries before a refusal is final. */
    public static final String RETRY_BUDGET = "retry-budget";

    /** Freezes one plan per tick; off, no plan is built and no plan order exists. */
    public static final String TICK_PLAN = "tick-plan";

    /** Grants the version of a write right domain when the plan is frozen; off, no slot exists and
     * every write carries none. */
    public static final String WRITE_VERSION_SLOTS = "write-version-slots";

    /** Grants the write right a frozen job declares; off, no token exists for any job and the
     * declaration is kept without being turned into a credential. */
    public static final String WRITE_OWNER_GRANTS = "write-owner-grants";

    /** Lets a declared slot claim the writes of its write set; off, no write is claimed and every
     * write keeps the default path. */
    public static final String WRITE_CONTROLLED_SLOT = "write-controlled-slot";

    /** Drives the frozen job graph, its gates and the metering point of the job layer; off. */
    public static final String JOB_GRAPH = "job-graph";

    /** Declares the rounds the chunk pipeline ran as jobs of the planning period; off. */
    public static final String PIPELINE_JOBS = "pipeline-jobs";

    /** Publishes the read-only aggregate identity of the frozen batch cells; off, the two
     * identity rows are not emitted and no aggregate is kept. The emitted form is the v2
     * since-reset window aggregate; the earlier per-freeze last aggregate is historic. */
    public static final String IDENTITY_DIGEST_FEATURE = "r02-identity-digest";

    /** Publishes the world-set readiness rows only while this instance switch is on; off, the
     * world rows are not emitted and no readout is updated. */
    public static final String WORLD_SET_READOUTS = "world-set-readouts";

    /** Converges every commit producer on the commit log; off, each producer keeps its own path. */
    public static final String COMMIT_LOG = "commit-log";

    /** Declares the versioned face of the commit log. */
    public static final String PRODUCT_COMMIT = "product-commit";

    /** The schema an operator declares for that face; the declared default declares none. */
    public static final String PRODUCT_SCHEMA_VERSION = "product-schema-version";

    public static final String EFFECT_CAPACITY_BYTES = "effect-capacity-bytes";

    public static final String EFFECT_CAPACITY_RECORDS = "effect-capacity-records";

    /** Upper bound of the declarations one tick may hand to the planning period. */
    public static final String JOB_QUEUE_CAP = "job-queue-cap";

    /** Capacity of one (world, domain) commit ring. */
    public static final String COMMIT_RING_CAP = "commit-ring-cap";

    /** How many recent plans the commit log may resolve the order of a commit against. */
    public static final String PLAN_HISTORY_CAP = "plan-history-cap";

    /** Runs the four detectors of the safety net and counts what they see; off. */
    public static final String SAFETY_NET = "safety-net";

    /** Lets a violation become an escalation candidate the net reports; off, it is only counted. */
    public static final String SAFETY_DEGRADE = "safety-degrade";

    /** How long the zero-effect detector waits before it judges a rung of the ladder. */
    public static final String SAFETY_ZERO_EFFECT_TICKS = "safety-zero-effect-ticks";

    /** How many violations of one kind in one world a tick may carry before the cascade stops. */
    public static final String SAFETY_CASCADE_CAP = "safety-cascade-cap";

    /** Publishes the control frame and the judgement frame of one tick as two separate exits; off. */
    public static final String DUAL_EXITS = "dual-exits";

    /** How many ticks the judgement exit folds into one of its windows; a declared value. */
    public static final String EXIT_WINDOW_TICKS = "exit-window-ticks";

    /** Lets the next plan consume the planning period's own readings of the previous tick; off. */
    public static final String PLAN_FEEDBACK = "plan-feedback";

    /** Turns the full-entity parallel write-wave pipeline on; off keeps the host path. */
    public static final String ENTITY_PARALLEL = "entity-parallel";

    /** Turns the parallel chunk, light, and background save pipeline on; off keeps the host path. */
    public static final String CHUNK_PARALLEL = "chunk-parallel";

    /** Retired legacy kinematics dispatch switch; always inactive. */
    public static final String DISPATCH_PARALLEL = "dispatch-parallel";

    /** Retired legacy kinematics identical-only switch; always inactive. */
    public static final String DISPATCH_IDENTICAL_ONLY = "dispatch-identical-only";

    /** Retired legacy kinematics takeover switch; always inactive. */
    public static final String DISPATCH_TAKEOVER = "dispatch-takeover";

    /** How many worker threads the pool holds; zero means derive it from the machine. */
    public static final String WORKER_COUNT = "worker-count";

    /** How many commit lanes own disjoint shards of the (world, domain) pairs; zero keeps every
     * commit call on the server thread. */
    public static final String COMMIT_LANES = "commit-lanes";

    /** How many batches may wait in the pool before the tick thread takes over. */
    public static final String WORKER_QUEUE_CAP = "worker-queue-cap";

    /** How many chunks one region covers on a side, the span of one batch. */
    public static final String WORKER_BATCH_CHUNKS = "worker-batch-chunks";

    /** How long the merge waits past the tick boundary before it cancels. */
    public static final String WORKER_DEADLINE_GRACE_MS = "worker-deadline-grace-ms";

    /** How many retryable faults a worker attempt may carry before it falls back. */
    public static final String WORKER_RETRY_BUDGET = "worker-retry-budget";

    public static final int INTENT_QUEUE_CAP_MAX = 65536;

    public static final int COMMIT_BUDGET_MAX = 4096;

    public static final int WORKER_COUNT_MAX = 8;

    public static final int WORKER_QUEUE_CAP_MAX = 256;

    public static final int WORKER_BATCH_CHUNKS_MAX = 64;

    public static final int WORKER_DEADLINE_GRACE_MS_MAX = 1000;

    public static final int WORKER_RETRY_BUDGET_MAX = 2;

    /** Upper bound of the declaration bound on the default path. The declared default is unchanged;
     * only a window that declares the scale path reads the wider bound it owns. */
    public static final int JOB_QUEUE_CAP_MAX = 4096;

    public static final int COMMIT_RING_CAP_MAX = 65536;

    public static final int PLAN_HISTORY_CAP_MAX = 64;

    public static final int SAFETY_ZERO_EFFECT_TICKS_MAX = 6000;

    public static final int EXIT_WINDOW_TICKS_MAX = 6000;

    public static final int SAFETY_CASCADE_CAP_MAX = 64;

    public static final int PRODUCT_SCHEMA_VERSION_MAX = 255;

    public static final int EFFECT_CAPACITY_BYTES_MAX = 1 << 30;

    public static final int EFFECT_CAPACITY_RECORDS_MAX = 1 << 20;

    /** The schema of the versioned columns this build reads and writes. It is a protocol identifier
     * and not a knob: another version is refused by name instead of being obeyed, and a test pins
     * this number to the typed schema of the log. */
    public static final int SUPPORTED_SCHEMA_VERSION = 1;

    /** The declared default of the schema column: nothing was declared. */
    public static final int SCHEMA_UNDECLARED = -1;

    public static final String REFUSAL_SCHEMA = "unsupported-schema";

    public static final String REFUSAL_EFFECT_BYTES = "effect-capacity-bytes";

    public static final String REFUSAL_EFFECT_RECORDS = "effect-capacity-records";

    /** The declared versioned face: what was asked for, whether this build can execute it, and the
     * piece that is missing when it cannot, instead of an empty table that reads healthy. */
    public record ProductCommit(boolean enabled, int schemaVersion, int effectCapacityBytes,
                                int effectCapacityRecords, boolean executable, String refusal) {
    }

    private KernelSettings() {
    }

    /** A piece of the kernel can be gated by a category other than its own - the call-site seams
     * live in the correctness-fixes category - so a reader that wants to know whether such a seam
     * is even in the bytecode asks the category switch through here. */
    public static boolean categoryEnabled(String category) {
        try {
            return PrtsSwitches.enabled(category);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean enabled() {
        try {
            return PrtsSwitches.enabled(CATEGORY);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private record HotFlags(int revision, boolean kernelEnabled, boolean enforceUnregisteredWrites,
                            boolean diagnosticsLogging, boolean selfTimers, boolean shareTable,
                            boolean waitRegistry, boolean refuseUnregisteredWaits,
                            boolean degradeActions, boolean waitActions, boolean writePathGuard,
                            boolean commitIntents, boolean routeUnregisteredWrites,
                            boolean entityParallel, boolean chunkParallel, boolean modParallel,
                            boolean regionBudgetSlicing, int regionBudgetTriggerMs,
                            int regionBudgetSliceMs, int regionBudgetOffenderMs, int waitBoundMs) {
    }

    private static volatile HotFlags hotFlagsCache;
    private static volatile boolean chunkParallelLive;
    private static volatile boolean entityParallelLive;
    private static volatile boolean modParallelLive;
    private static volatile boolean regionBudgetSlicingLive;
    private static volatile boolean selfTimersLive;

    private static HotFlags hotFlags() {
        int rev = PrtsConfigManager.revision();
        HotFlags current = hotFlagsCache;
        if (current != null && current.revision == rev) {
            return current;
        }
        boolean kernelOn = enabled();
        HotFlags fresh = new HotFlags(
            rev,
            kernelOn,
            feature(ENFORCE_UNREGISTERED_WRITES),
            feature(DIAGNOSTICS_LOGGING),
            feature(SELF_TIMERS),
            feature(SHARE_TABLE),
            feature(WAIT_REGISTRY),
            feature(REFUSE_UNREGISTERED_WAITS),
            feature(DEGRADE_ACTIONS),
            feature(WAIT_ACTIONS),
            feature(WRITE_PATH_GUARD),
            feature(COMMIT_INTENTS),
            feature(ROUTE_UNREGISTERED_WRITES),
            feature(ENTITY_PARALLEL),
            feature(CHUNK_PARALLEL),
            feature(MOD_PARALLEL),
            feature(REGION_BUDGET_SLICING),
            number(REGION_BUDGET_TRIGGER_MS),
            number(REGION_BUDGET_SLICE_MS),
            number(REGION_BUDGET_OFFENDER_MS),
            number(WAIT_BOUND_MS));
        hotFlagsCache = fresh;
        boolean entityOn = kernelOn && fresh.entityParallel;
        boolean chunkOn = kernelOn && fresh.chunkParallel;
        boolean modOn = entityOn && (fresh.modParallel || Boolean.getBoolean("arclight.prts.modParallel"));
        boolean budgetOn = (entityOn || chunkOn) && fresh.regionBudgetSlicing;
        boolean selfTimersOn = kernelOn && fresh.selfTimers && (fresh.diagnosticsLogging || fresh.degradeActions);
        if (entityParallelLive != entityOn) entityParallelLive = entityOn;
        if (chunkParallelLive != chunkOn) chunkParallelLive = chunkOn;
        if (modParallelLive != modOn) modParallelLive = modOn;
        if (regionBudgetSlicingLive != budgetOn) regionBudgetSlicingLive = budgetOn;
        if (selfTimersLive != selfTimersOn) selfTimersLive = selfTimersOn;
        return fresh;
    }

    /** Whether the fast cached/parallel explosion path is active (requires kernel enabled + parallel engine). */
    public static boolean explosionFast() {
        HotFlags flags = hotFlags();
        return flags.kernelEnabled && (flags.entityParallel || flags.chunkParallel);
    }

    /** Whether the unified opt-in full-entity parallel write-wave pipeline is active. */
    public static boolean entityParallel() {
        HotFlags flags = hotFlags();
        boolean active = flags.kernelEnabled && flags.entityParallel;
        if (entityParallelLive != active) {
            entityParallelLive = active;
        }
        return active;
    }

    /** Whether the unified opt-in parallel chunk/light/save pipeline is active. */
    public static boolean chunkParallel() {
        HotFlags flags = hotFlags();
        boolean active = flags.kernelEnabled && flags.chunkParallel;
        if (chunkParallelLive != active) {
            chunkParallelLive = active;
        }
        return active;
    }

    /**
     * Lock-free cached view of {@link #chunkParallel()} for inner per-block world-generation loops,
     * refreshed on every config revision change and chunk-stage boundary.
     */
    public static boolean chunkParallelFast() {
        return chunkParallelLive;
    }

    /** Lock-free cached view of {@link #entityParallel()} for per-packet and per-entity hot loops,
     * refreshed on every config revision change and tick boundary. */
    public static boolean entityParallelFast() {
        return entityParallelLive;
    }

    /** Lock-free cached view of whether either the entity or chunk parallel engine is active. */
    public static boolean entityOrChunkParallelFast() {
        return entityParallelLive || chunkParallelLive;
    }

    /** Whether third-party mod parallel compatibility scheduling (L1/L1.5) is active. */
    public static boolean modParallel() {
        HotFlags flags = hotFlags();
        boolean active = flags.kernelEnabled && flags.entityParallel
            && (flags.modParallel || Boolean.getBoolean("arclight.prts.modParallel"));
        if (modParallelLive != active) {
            modParallelLive = active;
        }
        return active;
    }

    /** Lock-free cached view of {@link #modParallel()} for hot per-tick mod wave checks. */
    public static boolean modParallelFast() {
        return modParallelLive;
    }

    /** Whether safe-point 128x128 sector overload tick slicing is active in kernel.yml. */
    public static boolean regionBudgetSlicing() {
        HotFlags flags = hotFlags();
        boolean active = flags.kernelEnabled && (flags.entityParallel || flags.chunkParallel) && flags.regionBudgetSlicing;
        if (regionBudgetSlicingLive != active) {
            regionBudgetSlicingLive = active;
        }
        return active;
    }

    /** Lock-free cached view of {@link #regionBudgetSlicing()} for hot per-tick admission checks. */
    public static boolean regionBudgetSlicingFast() {
        return regionBudgetSlicingLive;
    }

    /** Global MSPT threshold in milliseconds to trigger region budget slicing (cached per config revision). */
    public static int regionBudgetTriggerMs() {
        return hotFlags().regionBudgetTriggerMs;
    }

    /** Per-domain sector time-slice budget in milliseconds under overload (cached per config revision). */
    public static int regionBudgetSliceMs() {
        return hotFlags().regionBudgetSliceMs;
    }

    /** Single island/sector cost threshold in milliseconds before offender cooldown (cached per config revision). */
    public static int regionBudgetOffenderMs() {
        return hotFlags().regionBudgetOffenderMs;
    }

    public static boolean enforceUnregisteredWrites() {
        return hotFlags().enforceUnregisteredWrites;
    }

    /** Whether diagnostic console logs (busy-stall attribution and periodic evidence lines) are enabled. */
    public static boolean diagnosticsLogging() {
        return hotFlags().diagnosticsLogging || Boolean.getBoolean("arclight.prts.diagnosticsLogging");
    }

    public static boolean selfTimers() {
        HotFlags flags = hotFlags();
        selfTimersLive = enabled() && flags.selfTimers && (flags.diagnosticsLogging || flags.degradeActions);
        return flags.selfTimers;
    }

    /** Lock-free cached view of {@link #selfTimers()} gated by kernel enablement for per-mob hot paths. */
    public static boolean selfTimersFast() {
        return selfTimersLive;
    }

    public static boolean shareTable() {
        return hotFlags().shareTable;
    }

    public static boolean waitRegistry() {
        return hotFlags().waitRegistry;
    }

    public static boolean refuseUnregisteredWaits() {
        return hotFlags().refuseUnregisteredWaits;
    }

    public static boolean degradeActions() {
        return hotFlags().degradeActions;
    }

    public static int degradeRollbackTicks() {
        return clamp(number(DEGRADE_ROLLBACK_TICKS), 1, 600);
    }

    /** The read-only scale threshold; 2000 is the documented scale reference, not a measured
     * scheduling limit. */
    public static int scaleEntityBudget() {
        int raw = number(SCALE_ENTITY_BUDGET);
        if (entityParallel() && raw < 16384) {
            raw = 16384;
        }
        return clamp(raw, 1, 1_000_000);
    }

    public static int quotaEntityMs() {
        return clamp(number(QUOTA_ENTITY_MS), 0, 1000);
    }

    /** The per-family MACHINE wall-time quota; independent of the global tick budget. */
    public static int quotaMachineMs() {
        return clamp(number(QUOTA_MACHINE_MS), 0, 1000);
    }

    public static boolean waitActions() {
        return hotFlags().waitActions;
    }

    public static int waitRollbackTicks() {
        return clamp(number(WAIT_ROLLBACK_TICKS), 1, 600);
    }

    public static boolean writePathGuard() {
        return hotFlags().writePathGuard;
    }

    public static boolean commitIntents() {
        return hotFlags().commitIntents;
    }

    public static boolean routeUnregisteredWrites() {
        return hotFlags().routeUnregisteredWrites;
    }

    public static long selfWindowTicks() {
        return 20L * number(SELF_WINDOW_SECONDS);
    }

    public static long selfWarmupTicks() {
        return 20L * number(SELF_WARMUP_SECONDS);
    }

    public static double eBudgetMs() {
        return number(E_BUDGET_MS);
    }

    public static double worldShareMs() {
        return number(WORLD_SHARE_MS);
    }

    public static double reserveMs() {
        return number(RESERVE_MS);
    }

    public static double hostOverheadMs() {
        return number(HOST_OVERHEAD_MS);
    }

    public static int intentQueueCap() {
        return clamp(number(INTENT_QUEUE_CAP), 1, INTENT_QUEUE_CAP_MAX);
    }

    public static int commitBudget() {
        return clamp(number(COMMIT_BUDGET), 1, COMMIT_BUDGET_MAX);
    }

    /** Clamps one whole-number setting into its accepted range. The configuration layer already
     * clamps what it reads against the declared range; this is the second bound, at the point a
     * piece of the kernel turns the setting into work. */
    public static int clamp(int value, int low, int high) {
        return Math.min(high, Math.max(low, value));
    }

    public static int waitBoundMs() {
        return hotFlags().waitBoundMs;
    }

    public static int retryBudget() {
        return number(RETRY_BUDGET);
    }

    /** Retired legacy kinematics dispatch switch; superseded by {@link #entityParallel()}. */
    public static boolean dispatchParallel() {
        return false;
    }

    /** Retired legacy kinematics switch; superseded by {@link #entityParallel()}. */
    public static boolean dispatchIdenticalOnly() {
        return false;
    }

    /** Retired legacy kinematics switch; superseded by {@link #entityParallel()}. */
    public static boolean dispatchTakeover() {
        return false;
    }

    /** The declared worker count, clamped to the bound the declared mode owns: the historical one
     * unless the scale path is on. */
    public static int workerCountDeclared() {
        return clamp(number(WORKER_COUNT), 0, OwnerScale.workerCountMax());
    }

    /** The declared commit lane count; zero keeps every commit call on the server thread. */
    public static int commitLanes() {
        return clamp(number(COMMIT_LANES), 0, OwnerScale.workerCountMax());
    }

    public static int workerQueueCap() {
        int raw = number(WORKER_QUEUE_CAP);
        if (entityParallel() && raw < 4096) {
            raw = 4096;
        }
        return clamp(raw, 1, OwnerScale.workerQueueCapMax());
    }

    public static int workerBatchChunks() {
        return clamp(number(WORKER_BATCH_CHUNKS), 1, WORKER_BATCH_CHUNKS_MAX);
    }

    public static int workerDeadlineGraceMs() {
        return clamp(number(WORKER_DEADLINE_GRACE_MS), 0, WORKER_DEADLINE_GRACE_MS_MAX);
    }

    public static int workerRetryBudget() {
        return clamp(number(WORKER_RETRY_BUDGET), 0, WORKER_RETRY_BUDGET_MAX);
    }

    public static boolean tickPlan() {
        return feature(TICK_PLAN) || entityParallel();
    }

    public static boolean writeVersionSlots() {
        return feature(WRITE_VERSION_SLOTS) || entityParallel();
    }

    public static boolean writeOwnerGrants() {
        return feature(WRITE_OWNER_GRANTS) || entityParallel();
    }

    public static boolean writeControlledSlot() {
        return feature(WRITE_CONTROLLED_SLOT) || entityParallel();
    }

    public static boolean jobGraph() {
        return feature(JOB_GRAPH) || entityParallel();
    }

    public static boolean pipelineJobs() {
        return feature(PIPELINE_JOBS);
    }

    public static boolean r02IdentityDigest() {
        return feature(IDENTITY_DIGEST_FEATURE);
    }

    public static boolean worldSetReadouts() {
        return feature(WORLD_SET_READOUTS);
    }

    public static boolean commitLog() {
        return feature(COMMIT_LOG) || entityParallel();
    }

    /** The declaration bound, clamped to the bound the declared mode owns: the historical one unless
     * the scale path is on. */
    public static int jobQueueCap() {
        int raw = number(JOB_QUEUE_CAP);
        if (entityParallel() && raw < 16384) {
            raw = 16384;
        }
        return clamp(raw, 1, OwnerScale.seatBound());
    }

    public static int commitRingCap() {
        int raw = number(COMMIT_RING_CAP);
        if (entityParallel() && raw < 32768) {
            raw = 32768;
        }
        return clamp(raw, 1, COMMIT_RING_CAP_MAX);
    }

    public static int planHistoryCap() {
        return clamp(number(PLAN_HISTORY_CAP), 1, PLAN_HISTORY_CAP_MAX);
    }

    public static ProductCommit productCommit() {
        boolean auto = entityParallel();
        boolean enabled = feature(PRODUCT_COMMIT) || auto;
        int schemaVersion = number(PRODUCT_SCHEMA_VERSION);
        int capacityBytes = number(EFFECT_CAPACITY_BYTES);
        int capacityRecords = number(EFFECT_CAPACITY_RECORDS);
        if (auto) {
            if (schemaVersion <= 0) {
                schemaVersion = SUPPORTED_SCHEMA_VERSION;
            }
            if (capacityBytes < 268_435_456) {
                capacityBytes = 268_435_456;
            }
            if (capacityRecords < 16_384) {
                capacityRecords = 16_384;
            }
        }
        String refusal = "";
        if (enabled) {
            if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
                refusal = REFUSAL_SCHEMA;
            } else if (capacityBytes <= 0) {
                refusal = REFUSAL_EFFECT_BYTES;
            } else if (capacityRecords <= 0) {
                refusal = REFUSAL_EFFECT_RECORDS;
            }
        }
        return new ProductCommit(enabled, schemaVersion, capacityBytes, capacityRecords,
            enabled && refusal.isEmpty(), refusal);
    }

    public static boolean safetyNet() {
        return feature(SAFETY_NET);
    }

    public static boolean safetyDegrade() {
        return feature(SAFETY_DEGRADE);
    }

    public static int safetyZeroEffectTicks() {
        return clamp(number(SAFETY_ZERO_EFFECT_TICKS), 1, SAFETY_ZERO_EFFECT_TICKS_MAX);
    }

    public static int safetyCascadeCap() {
        return clamp(number(SAFETY_CASCADE_CAP), 1, SAFETY_CASCADE_CAP_MAX);
    }

    public static boolean dualExits() {
        return feature(DUAL_EXITS);
    }

    public static int exitWindowTicks() {
        return clamp(number(EXIT_WINDOW_TICKS), 1, EXIT_WINDOW_TICKS_MAX);
    }

    public static boolean planFeedback() {
        return feature(PLAN_FEEDBACK);
    }

    private static boolean feature(String name) {
        try {
            return PrtsConfigManager.feature(CATEGORY, name);
        } catch (Throwable ignored) {
            return declaredFeature(name);
        }
    }

    private static int number(String name) {
        try {
            return PrtsConfigManager.number(CATEGORY, name);
        } catch (Throwable ignored) {
            return declaredNumber(name);
        }
    }

    private static boolean declaredFeature(String name) {
        PrtsConfigManager.Entry entry = PrtsConfigManager.entries().get(CATEGORY);
        Boolean value = entry == null ? null : entry.features().get(name);
        if (value == null) {
            throw new IllegalArgumentException("the kernel category declares no feature " + name);
        }
        return value;
    }

    private static int declaredNumber(String name) {
        PrtsConfigManager.Entry entry = PrtsConfigManager.entries().get(CATEGORY);
        PrtsConfigManager.IntSetting setting = entry == null ? null : entry.numbers().get(name);
        if (setting == null) {
            throw new IllegalArgumentException("the kernel category declares no setting " + name);
        }
        return setting.defaultValue();
    }
}
