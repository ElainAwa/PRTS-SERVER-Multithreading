/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture;
import io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueWindow;
import io.izzel.arclight.common.prts.support.EntityEligibility;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.server.MinecraftServerBridge;
import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.UpdateIdentityTrace;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.decision.EventChainAdmission;
import io.izzel.arclight.common.prts.kernel.config.OwnerScale;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.jobs.WorkAccount;
import net.minecraft.server.MinecraftServer;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** The owner phase: rest rows are selected first, then (when declared) walking/standing AI rows;
 * both run from the host pre-tick wrapper. The walking slice is non-sleeping, non-PANIC/hurt AI
 * Villagers and executes the original server-thread tick without REST intent contracts. */
public final class ServerThreadOwnerPhase {

    /** A selection memory guard rather than a production ceiling: the wider due-row pass must not
     * be capped by the old eight-row evidence fixture. The scale path reads its own bound instead,
     * up to the seats it may declare, and reports every row this guard left to the host. */
    public static final int MAX_ROWS = 4096;
    public static final String TRACE_PROPERTY = "arclight.prts.ownerPhaseTrace";
    private static final Map<String, LevelPhase> PENDING = new LinkedHashMap<>();
    private static volatile boolean phaseActive;
    private static volatile MinecraftServer hostServer;
    private static volatile ServerLevel activeSingleLevel;
    private static volatile LevelPhase activeSinglePhase;
    private static long totalSelected;
    private static long totalExecuted;
    private static long totalFallback;
    private static long totalCompat;
    private static long totalLeft;
    private static volatile int lastSelected;
    public static final String BATCH_PROPERTY = "arclight.prts.ownerBatch";
    public static final String BATCH_PARALLEL_PROPERTY = "arclight.prts.ownerBatchParallel";
    private static final java.util.Set<EntityUpdateSegmentPolicy.Segment> DECLARED_SEGMENTS =
        EntityUpdateSegmentPolicy.workerSegments();
    record DeferredRow(LevelPhase phase, ServerLevel level, Mob mob,
                               net.minecraft.world.entity.Entity entity, long hostStep,
                               boolean rest, OwnerControlledWrite.Admission admission,
                               RowIdentity identity) {
        DeferredRow(LevelPhase phase, ServerLevel level, Mob mob,
                    net.minecraft.world.entity.Entity entity, long hostStep) {
            this(phase, level, mob, entity, hostStep, false, null, null);
        }

        DeferredRow(LevelPhase phase, ServerLevel level, Mob mob,
                    net.minecraft.world.entity.Entity entity, long hostStep, boolean rest) {
            this(phase, level, mob, entity, hostStep, rest, null, null);
        }

        DeferredRow(LevelPhase phase, ServerLevel level, Mob mob,
                    net.minecraft.world.entity.Entity entity, long hostStep, boolean rest,
                    OwnerControlledWrite.Admission admission) {
            this(phase, level, mob, entity, hostStep, rest, admission, null);
        }

        /** Temporary view for the Villager-only behaviour still wired to the common row. */
        Villager villagerView() {
            return (Villager) mob;
        }

        boolean villagerRow() {
            return mob instanceof Villager;
        }

        boolean passiveRow() {
            return mob instanceof Cow || mob instanceof Sheep;
        }

        boolean mobRow() {
            return mob != null;
        }
    }
    private static final List<DeferredRow> DEFERRED = new ArrayList<>();
    private static final EntityIdTables.FastEntityIdSet DEFERRED_IDS = new EntityIdTables.FastEntityIdSet(1024);
    static int highWaterEntityId = 1024;
    private static final ArrayList<io.izzel.arclight.common.prts.kernel.commit.CommitTicket>
        REUSED_FINISH_TICKETS = new ArrayList<>(1024);
    private static final ArrayList<io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome>
        REUSED_FINISH_OUTCOMES = new ArrayList<>(1024);
    private static boolean finishListsInUse;
    private static final java.util.Map<DeferredRow, OwnerControlledWrite.Admission> ROW_ADMISSION_MAP =
        new java.util.AbstractMap<>() {
            @Override
            public OwnerControlledWrite.Admission get(Object key) {
                return key instanceof DeferredRow r ? r.admission() : null;
            }

            @Override
            public boolean containsKey(Object key) {
                return key instanceof DeferredRow r && r.admission() != null;
            }

            @Override
            public java.util.Set<Entry<DeferredRow, OwnerControlledWrite.Admission>> entrySet() {
                return java.util.Set.of();
            }
        };
    /** Bodies whose batch returned before the body stopped: the next batch must not start while one
     * of them may still touch shared state. The references are kept until the future settles. */
    private static final List<WorkerPool.GenericHandle> IN_FLIGHT =
        new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile java.util.function.Consumer<net.minecraft.world.entity.Entity> postReplay;
    private static volatile java.util.function.Predicate<net.minecraft.world.entity.Entity> workerPreDispatcher;
    private static volatile java.util.function.Predicate<net.minecraft.world.entity.Entity> hostOnlyPreDispatcher;
    private static volatile java.util.function.BooleanSupplier hostPreRequiredCheck;
    private static volatile java.util.function.Consumer<net.minecraft.world.entity.Entity> workerPostDispatcher;
    private static volatile java.util.function.Consumer<net.minecraft.world.entity.Entity> hostOnlyPostReplay;
    private static volatile java.util.function.BooleanSupplier hostPostRequiredCheck;
    private static volatile java.util.function.Predicate<net.minecraft.world.entity.Entity> entityHostPostFilter;
    private static volatile java.util.function.BooleanSupplier soloPostCheck;
    private static volatile java.util.function.IntConsumer soloPostBatchRecorder;
    private static volatile java.util.function.BooleanSupplier soloPreCheck;
    private static volatile java.util.function.IntConsumer soloPreBatchRecorder;
    private static volatile java.util.function.Predicate<net.minecraft.world.entity.Entity> preDispatcher;
    private static final Map<String, LevelPhase> REUSABLE_PHASES = new LinkedHashMap<>();

    private ServerThreadOwnerPhase() {
    }

    /** Whether the owner phase is active right now; a cheap static read for host-side accounting. */
    public static boolean ownerPhaseActive() {
        return phaseActive;
    }

    private enum Slice { REST, WALK }

    /** The exact logical row of one selected entity: the incarnation and object a due row was read
     * from, its uuid and object generation, and the update tick it is being handed for. A short id
     * never stands for this identity. */
    record RowIdentity(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                       long generation, int updateTick,
                       io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations.Entry genEntry) {
        RowIdentity(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                    long generation, int updateTick) {
            this(worldId, worldEpoch, uuidHigh, uuidLow, generation, updateTick, null);
        }
    }

    /** Dense bit-backed entity-id set with IntOpenHashSet spillover for negative or very large ids. */

    static final class LevelPhase {

        ServerLevel level;
        io.izzel.arclight.common.prts.kernel.plan.TickPlan frozenPlan;
        io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations frozenDeclarations;
        final EntityIdTables.FastEntityIdMap<net.minecraft.world.entity.Entity> rows;
        final EntityIdTables.FastEntityIdLongMap hostSteps;
        final EntityIdTables.FastEntityIdMap<Slice> slice;
        int walkSelected;
        int walkExecuted;
        int preSeen;
        int expectedPost;
        int postSeen;
        int postDuplicate;
        int leftGone;
        int leftInactive;
        int leftPreCanceled;
        int leftNoPre;
        int leftBodySkipped;
        final EntityIdTables.FastEntityIdSet preSeenRows;
        final IntOpenHashSet preCanceledRows = new IntOpenHashSet(16);
        final IntOpenHashSet inactiveRows = new IntOpenHashSet(16);
        final EntityIdTables.FastEntityIdSet expectedPostRows;
        final EntityIdTables.FastEntityIdSet postSeenRows;
        final EntityIdTables.FastEntityIdSet preAdmittedControlled;
        final EntityIdTables.FastEntityIdSet preAdmittedChecked;
        int selected;
        int executed;
        int fallback;
        int compat;
        int terminal;
        final Int2ObjectOpenHashMap<String> nativeSkips = new Int2ObjectOpenHashMap<>(16);
        final EntityIdTables.FastEntityIdMap<RowIdentity> identities;
        final EntityIdTables.FastEntityIdMap<OwnerControlledWrite.Admission> preparedAdmissions;
        /** The early read component of this level tick, started at the pre-tick freeze; null keeps
         * the legacy path for this tick. */
        NativeEntityPump.Component component;
        OwnerControlledWrite.PrepareContext prepareContext;
        int truncated;
        long skipsAtStart;
        long tick;
        boolean batchEnabled;
        boolean activationCheck;

        LevelPhase() {
            this(64);
        }

        LevelPhase(int expectedRows) {
            int cap = Math.min(262144, Math.max(16, Math.max(expectedRows, highWaterEntityId)));
            this.rows = new EntityIdTables.FastEntityIdMap<>(cap);
            this.hostSteps = new EntityIdTables.FastEntityIdLongMap(cap);
            this.slice = new EntityIdTables.FastEntityIdMap<>(cap);
            this.preSeenRows = new EntityIdTables.FastEntityIdSet(cap);
            this.expectedPostRows = new EntityIdTables.FastEntityIdSet(cap);
            this.postSeenRows = new EntityIdTables.FastEntityIdSet(cap);
            this.preAdmittedControlled = new EntityIdTables.FastEntityIdSet(cap);
            this.preAdmittedChecked = new EntityIdTables.FastEntityIdSet(cap);
            this.identities = new EntityIdTables.FastEntityIdMap<>(cap);
            this.preparedAdmissions = new EntityIdTables.FastEntityIdMap<>(cap);
        }

        void reset() {
            this.level = null;
            this.frozenPlan = null;
            this.frozenDeclarations = null;
            this.rows.clear();
            this.hostSteps.clear();
            this.slice.clear();
            this.walkSelected = 0;
            this.walkExecuted = 0;
            this.preSeen = 0;
            this.expectedPost = 0;
            this.postSeen = 0;
            this.postDuplicate = 0;
            this.leftGone = 0;
            this.leftInactive = 0;
            this.leftPreCanceled = 0;
            this.leftNoPre = 0;
            this.leftBodySkipped = 0;
            this.preSeenRows.clear();
            if (!this.preCanceledRows.isEmpty()) {
                this.preCanceledRows.clear();
            }
            if (!this.inactiveRows.isEmpty()) {
                this.inactiveRows.clear();
            }
            this.expectedPostRows.clear();
            this.postSeenRows.clear();
            this.preAdmittedControlled.clear();
            this.preAdmittedChecked.clear();
            this.selected = 0;
            this.executed = 0;
            this.fallback = 0;
            this.compat = 0;
            this.terminal = 0;
            if (!this.nativeSkips.isEmpty()) {
                this.nativeSkips.clear();
            }
            this.identities.clear();
            this.preparedAdmissions.clear();
            this.component = null;
            this.prepareContext = null;
            this.truncated = 0;
            this.skipsAtStart = 0L;
            this.tick = 0L;
            this.batchEnabled = false;
        }
    }

    private static LevelPhase borrowPhase(String dimension, int expectedRows) {
        LevelPhase reused = REUSABLE_PHASES.remove(dimension);
        if (reused != null) {
            reused.reset();
            return reused;
        }
        return new LevelPhase(expectedRows);
    }

    private static java.util.List<net.minecraft.world.entity.Entity> capturedDueEntities;

    /** Clears the transient live due-entity reference after enter finishes. */
    public static void clearCapturedDueEntities() {
        capturedDueEntities = null;
    }

    /** Exposes the cached snapshot array of EntityTickList for parallel due-window capture. */
    public interface EntityTickListSnapshot {
        net.minecraft.world.entity.Entity[] prts$snapshotArray();

        default long prts$mutationEpoch() {
            return -1L;
        }
    }

    /** Filters and captures due entities directly from a snapshot array in one parallel pass. */
    public static boolean captureDueSnapshotParallel(
            net.minecraft.world.entity.Entity[] snapshot,
            java.util.function.Predicate<net.minecraft.world.entity.Entity> shouldDiscard,
            java.util.function.Predicate<net.minecraft.world.entity.Entity> isFrozen,
            java.util.function.LongPredicate inEntityTickingRange,
            java.util.ArrayList<net.minecraft.world.entity.Entity> dueOut) {
        int count = snapshot.length;
        WorkerPool pool = SharedRuntime.shared().pool();
        if (count < 512 || pool == null || !pool.accepting() || pool.count() <= 1) {
            return false;
        }
        boolean ownershipLive = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.live();
        EntityDueWindow.Row[] built = new EntityDueWindow.Row[count];
        net.minecraft.world.entity.Entity[] kept = new net.minecraft.world.entity.Entity[count];
        int maxSlots = pool.scanSlots(count, 256);
        int[] sliceCounts = new int[maxSlots];
        io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus[] censuses =
            new io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus[maxSlots];
        int usedSlots = pool.parallelForIndexed(count, 256, maxSlots, (slot, from, to) -> {
            io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus sliceCensus =
                censuses[slot];
            if (sliceCensus == null) {
                sliceCensus =
                    new io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus();
                censuses[slot] = sliceCensus;
            }
            long[] cacheKeys = new long[256];
            byte[] cacheState = new byte[256];
            Class<?>[] cc = new Class<?>[2];
            String[] nc = new String[2];
            int localKept = 0;
            for (int i = from; i < to; i++) {
                net.minecraft.world.entity.Entity entity = snapshot[i];
                if (entity == null || entity.isRemoved() || shouldDiscard.test(entity)
                    || isFrozen.test(entity)) {
                    continue;
                }
                long chunkLong = entity.chunkPosition().toLong();
                int cx = (int) chunkLong;
                int cz = (int) (chunkLong >>> 32);
                int idx = (cx & 15) | ((cz & 15) << 4);
                boolean inRange;
                byte st = cacheState[idx];
                if (st != 0 && cacheKeys[idx] == chunkLong) {
                    inRange = st == 1;
                } else {
                    inRange = inEntityTickingRange.test(chunkLong);
                    cacheKeys[idx] = chunkLong;
                    cacheState[idx] = (byte) (inRange ? 1 : 2);
                }
                if (inRange) {
                    kept[i] = entity;
                    built[i] = EntityDueCapture.buildRow(entity, sliceCensus, ownershipLive, cc, nc);
                    localKept++;
                }
            }
            sliceCounts[slot] += localKept;
        });
        int totalKept = 0;
        for (int s = 0; s < usedSlots; s++) {
            totalKept += sliceCounts[s];
            if (censuses[s] != null) {
                censuses[s].flush();
            }
        }
        dueOut.clear();
        dueOut.ensureCapacity(totalKept);
        if (totalKept == count) {
            for (int i = 0; i < count; i++) {
                dueOut.add(kept[i]);
            }
            capturedDueEntities = dueOut;
            EntityDueCapture.appendRows(built, count);
            return true;
        }
        EntityDueWindow.Row[] compact = new EntityDueWindow.Row[totalKept];
        int out = 0;
        for (int i = 0; i < count; i++) {
            net.minecraft.world.entity.Entity e = kept[i];
            if (e != null) {
                dueOut.add(e);
                compact[out++] = built[i];
            }
        }
        capturedDueEntities = dueOut;
        EntityDueCapture.appendRows(compact, out);
        return true;
    }

    /** Captures a level's due entities into EntityDueCapture, fanning out across the worker pool for large tick lists. */
    public static void captureDueEntities(java.util.List<net.minecraft.world.entity.Entity> entities) {
        capturedDueEntities = entities;
        int count = entities.size();
        if (count == 0) {
            return;
        }
        WorkerPool pool = SharedRuntime.shared().pool();
        if (count < 512 || pool == null || !pool.accepting() || pool.count() <= 1) {
            for (int i = 0; i < count; i++) {
                EntityDueCapture.row(entities.get(i));
            }
            return;
        }
        boolean ownershipLive = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.live();
        EntityDueWindow.Row[] built = new EntityDueWindow.Row[count];
        int maxSlots = pool.scanSlots(count, 256);
        io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus[] censuses =
            new io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus[maxSlots];
        int usedSlots = pool.parallelForIndexed(count, 256, maxSlots, (slot, from, to) -> {
            io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus sliceCensus =
                censuses[slot];
            if (sliceCensus == null) {
                sliceCensus =
                    new io.izzel.arclight.common.prts.support.PrtsEntityCapability.BatchCensus();
                censuses[slot] = sliceCensus;
            }
            Class<?>[] cc = new Class<?>[2];
            String[] nc = new String[2];
            for (int i = from; i < to; i++) {
                built[i] = EntityDueCapture.buildRow(entities.get(i), sliceCensus,
                    ownershipLive, cc, nc);
            }
        });
        for (int s = 0; s < usedSlots; s++) {
            if (censuses[s] != null) {
                censuses[s].flush();
            }
        }
        EntityDueCapture.appendRows(built, count);
    }

    /** Marks due rows of this level; only this level's outstanding set is cleared. */
    public static void enter(ServerLevel level, EntityDueCapture.Window window) {
        java.util.List<net.minecraft.world.entity.Entity> dueEntities = capturedDueEntities;
        capturedDueEntities = null;
        if (!EntityRowOwnershipWindow.enabled() || level == null || window == null) {
            return;
        }
        if (!OwnerFullGate.fullEnabled(
            io.izzel.arclight.common.prts.kernel.KernelModule.instance()
                .ownerSyncListeners().admission())) {
            return;
        }
        long planStartedAt = System.nanoTime();
        String dimension = dimensionKey(level);
        EntityDueWindow.World targetWorld = findTargetWorld(window, dimension);
        int expectedRows = targetWorld == null ? 0 : targetWorld.rows().size();
        LevelPhase phase = borrowPhase(dimension, expectedRows);
        phase.level = level;
        phase.tick = level.getServer().getTickCount();
        phase.skipsAtStart = RestOwnerWiring.skips();
        io.izzel.arclight.common.prts.kernel.KernelModule module =
            io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        long worldEpoch = module.guard().worldEpochs().epochOf(dimension);
        List<net.minecraft.world.entity.Entity> selected = select(level, targetWorld, dimension,
            worldEpoch, phase, dueEntities);
        // Only rows that will be deferred into the controlled batch are declared: a declared seat
        // that never starts would hold the pair's order and block every later controlled row.
        List<net.minecraft.world.entity.Entity> declared = new ArrayList<>(selected.size());
        boolean batchOn = batchEnabled();
        phase.batchEnabled = batchOn;
        if (batchOn) {
            boolean restSlice = OwnerZoneAdmission.restSlice();
            for (net.minecraft.world.entity.Entity candidate : selected) {
                int id = candidate.getId();
                Slice candidateSlice = phase.slice.get(id);
                if ((candidateSlice == Slice.WALK || (candidateSlice == Slice.REST && restSlice))
                    && (phase.preAdmittedControlled.contains(id)
                        || (!phase.preAdmittedChecked.contains(id) && admitsControlledBody(candidate)))) {
                    declared.add(candidate);
                }
            }
        }
        // Safe point: the host's due window is frozen and every check above read live state; the one
        // plan service now freezes the current tick with these rows declared, before any body runs.
        // The scale path counts its own tick here and tells the intake how many seats this freeze
        // needs, so the declaration bound and the plan bound answer the same number.
        if (OwnerScale.enabled()) {
            OwnerScale.beginTick(phase.tick);
            OwnerScale.armSeats(declared.size());
        }
        io.izzel.arclight.common.prts.kernel.EntityDeclarationIntake.arm(level, window, declared);
        module.freezeAtEntityPhase(phase.tick, declared.isEmpty() ? null : dimension);
        phase.frozenPlan = module.plans().latest();
        phase.frozenDeclarations = module.declarations();
        phase.prepareContext = declared.isEmpty() ? null : OwnerControlledWrite.prepareContext(level);
        if (phase.prepareContext != null && !declared.isEmpty()) {
            OwnerControlledWrite.prepareBatchParallel(phase.prepareContext, declared,
                phase.identities, SharedRuntime.shared().pool(), phase.preparedAdmissions);
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
            .noteOwnerPlanNanos(System.nanoTime() - planStartedAt);
        phase.selected = selected.size();
        lastSelected = selected.size();
        if (trace() && (!selected.isEmpty() || levelIdRows(window, dimension) > 0)) {
            System.out.println("[PRTS] owner-phase selected=" + selected.size()
                + " pending=" + phase.rows.size() + " reasons="
                + histogram(window, dimension));
        }
        if (trace() && phase.walkSelected > 0) {
            System.out.println("[PRTS] owner-walk selected=" + phase.walkSelected
                + " total=" + selected.size());
        }
        PENDING.put(dimension, phase);
        if (PENDING.size() == 1) {
            activeSingleLevel = level;
            activeSinglePhase = phase;
        } else {
            activeSingleLevel = null;
            activeSinglePhase = null;
        }
        phaseActive = true;
    }

    private static OwnerControlledWrite.PrepareContext currentPrepareContext(
            LevelPhase phase, ServerLevel level) {
        OwnerControlledWrite.PrepareContext cached = phase.prepareContext;
        if (OwnerControlledWrite.contextCurrent(cached)) {
            return cached;
        }
        cached = OwnerControlledWrite.prepareContext(level);
        phase.prepareContext = cached;
        return cached;
    }

    private static boolean admitsControlledBody(Mob mob) {
        return EntityUpdateSegmentPolicy.admitsWorker(DECLARED_SEGMENTS)
            && OwnerTypeAdmission.admits(mob) && ServerAiStepPrefixProgram.admits(mob);
    }

    private static boolean admitsControlledBody(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof Mob mob) {
            return admitsControlledBody(mob);
        }
        return entity != null && EntityUpdateSegmentPolicy.admitsWorker(DECLARED_SEGMENTS)
            && OwnerTypeAdmission.admits(entity) && ServerAiStepPrefixProgram.admitsEntity(entity);
    }

    /** Refuses host entry while an older obligation owns this exact actor and accounts for any new frozen seat. */
    public static boolean skipRetainedHostEntry(ServerLevel level, net.minecraft.world.entity.Entity entity) {
        if (!EntityRowOwnershipWindow.enabled() || entity == null || entity.level() != level) {
            return false;
        }
        LevelPhase phase = PENDING.get(dimensionKey(level));
        if (!ownedByOldComponent(entity, phase)) {
            return false;
        }
        if (phase != null && sameLogicalRow(phase, phase.rows.get(entity.getId()), entity)) {
            noteNativeSkip(level, entity, "old-obligation");
            traceHostSkip(phase, entity);
        }
        return true;
    }

    /**
     * Whether an older, still-unsettled component owns this object, so the host must skip it even
     * when this tick's phase does not select it. The identity is the exact incarnation + uuid +
     * object generation; the current tick's own component is not treated as "old".
     */
    static boolean ownedByOldComponent(net.minecraft.world.entity.Entity entity, LevelPhase phase) {
        var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (entity == null || module == null) {
            return false;
        }
        String worldId = dimensionKey(entity.level());
        boolean hasWorldEntityIsolation = isolatedEntityFilterFor(module.owners(), worldId).hasEntries();
        if (!NativeEntityPump.hasPendingComponents() && !NativeEntityPump.hasRetainedObligations()
            && !hasWorldEntityIsolation) {
            return false;
        }
        // Always take the live object identity: a reused short id must never inherit an older
        // phase's uuid/generation and wrongly block the new object.
        long worldEpoch = module.guard().worldEpochs().epochOf(worldId);
        java.util.UUID uuid = entity.getUUID();
        long uuidHigh = uuid.getMostSignificantBits();
        long uuidLow = uuid.getLeastSignificantBits();
        long generation = io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations
            .shared().generationOf(worldId, uuid);
        if (worldEpoch <= 0L || generation <= 0L) {
            return false;
        }
        if (hasWorldEntityIsolation
            && actorIsolated(module.owners(), worldId, worldEpoch, uuidHigh, uuidLow, generation)) {
            return true;
        }
        if (!NativeEntityPump.owns(worldId, worldEpoch, uuidHigh, uuidLow, generation)) {
            return false;
        }
        // The current tick's component managing this exact object is the normal deferral, not an
        // old debt; the check is by object identity, not the live tick count.
        return phase == null || phase.component == null
            || !phase.component.manages(worldId, worldEpoch, uuidHigh, uuidLow, generation);
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, IsolatedEntityFilter>
        ISOLATED_ENTITY_FILTERS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Immutable per-world parsed filter for isolated entity-state domains, rebuilt only when
     * {@link io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry#isolationVersion()} changes. */
    static final class IsolatedEntityFilter {

        static final IsolatedEntityFilter EMPTY = new IsolatedEntityFilter(
            null, -1L, new long[0], new long[0], new long[0]);

        private final io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry;
        private final long version;
        private final long[] uuidHighs;
        private final long[] uuidLows;
        private final long[] generations;

        private IsolatedEntityFilter(
                io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry,
                long version, long[] uuidHighs, long[] uuidLows, long[] generations) {
            this.registry = registry;
            this.version = version;
            this.uuidHighs = uuidHighs;
            this.uuidLows = uuidLows;
            this.generations = generations;
        }

        boolean hasEntries() {
            return this.uuidHighs.length > 0;
        }

        boolean matches(io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry owners,
                        String worldId, long worldEpoch, net.minecraft.world.entity.Entity entity) {
            int n = this.uuidHighs.length;
            if (n == 0 || entity == null || owners == null || worldEpoch <= 0L) {
                return false;
            }
            java.util.UUID uuid = entity.getUUID();
            long hi = uuid.getMostSignificantBits();
            long lo = uuid.getLeastSignificantBits();
            for (int i = 0; i < n; i++) {
                if (this.uuidHighs[i] == hi && this.uuidLows[i] == lo) {
                    long gen = io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations
                        .shared().generationOf(worldId, uuid);
                    if (gen > 0L && gen == this.generations[i]
                        && actorIsolated(owners, worldId, worldEpoch, hi, lo, gen)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    static IsolatedEntityFilter isolatedEntityFilterFor(
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry owners, String worldId) {
        if (owners == null || worldId == null || !owners.hasAnyIsolated()) {
            return IsolatedEntityFilter.EMPTY;
        }
        long ver = owners.isolationVersion();
        IsolatedEntityFilter cached = ISOLATED_ENTITY_FILTERS.get(worldId);
        if (cached != null && cached.registry == owners && cached.version == ver) {
            return cached;
        }
        List<io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.OwnershipDomain> domains =
            owners.isolatedEntityStateDomains(worldId);
        if (domains.isEmpty()) {
            IsolatedEntityFilter empty = new IsolatedEntityFilter(owners, ver, new long[0], new long[0], new long[0]);
            ISOLATED_ENTITY_FILTERS.put(worldId, empty);
            return empty;
        }
        long[] highs = new long[domains.size()];
        long[] lows = new long[domains.size()];
        long[] gens = new long[domains.size()];
        int count = 0;
        for (int i = 0, n = domains.size(); i < n; i++) {
            String id = domains.get(i).domainId();
            int p1 = id.indexOf(':');
            int p2 = p1 < 0 ? -1 : id.indexOf(':', p1 + 1);
            int p3 = p2 < 0 ? -1 : id.indexOf(':', p2 + 1);
            if (p1 > 0 && p2 > p1 + 1 && p3 > p2 + 1 && p3 + 1 < id.length()) {
                try {
                    highs[count] = Long.parseLong(id.substring(p1 + 1, p2));
                    lows[count] = Long.parseLong(id.substring(p2 + 1, p3));
                    gens[count] = Long.parseLong(id.substring(p3 + 1));
                    count++;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (count < highs.length) {
            highs = java.util.Arrays.copyOf(highs, count);
            lows = java.util.Arrays.copyOf(lows, count);
            gens = java.util.Arrays.copyOf(gens, count);
        }
        IsolatedEntityFilter built = new IsolatedEntityFilter(owners, ver, highs, lows, gens);
        ISOLATED_ENTITY_FILTERS.put(worldId, built);
        return built;
    }

    static boolean actorIsolated(
            io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry registry, String worldId,
            long worldEpoch, long uuidHigh, long uuidLow, long generation) {
        String domain = "entity-state:" + uuidHigh + ":" + uuidLow + ":" + generation;
        synchronized (registry) {
            return registry.isIsolated(worldId, domain)
                && registry.lookup(worldId, io.izzel.arclight.common.prts.kernel.auth.WriteLevel.OBJECT, domain)
                    .filter(token -> token.worldEpoch() == worldEpoch).isPresent();
        }
    }

    /** Whether this tick's component holds this exact live object's read right. */
    static boolean managedByCurrentComponent(net.minecraft.world.entity.Entity entity,
                                             LevelPhase phase) {
        if (entity == null || phase == null || phase.component == null) {
            return false;
        }
        String worldId = dimensionKey(entity.level());
        long worldEpoch = io.izzel.arclight.common.prts.kernel.KernelModule.instance()
            .guard().worldEpochs().epochOf(worldId);
        return phase.component.manages(worldId, worldEpoch,
            entity.getUUID().getMostSignificantBits(),
            entity.getUUID().getLeastSignificantBits(),
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations.shared()
                .generationOf(worldId, entity.getUUID().getMostSignificantBits(),
                    entity.getUUID().getLeastSignificantBits()));
    }

    /** Whether this entity is selected and still pending in the current level tick, or still owed by
     * an older unsettled component. */
    public static boolean hasPending(net.minecraft.world.entity.Entity entity) {
        if (entity == null || !phaseActive) {
            return false;
        }
        LevelPhase phase = phaseOf(entity);
        if (ownedByOldComponent(entity, phase)) {
            return true;
        }
        if (phase == null) {
            return false;
        }
        net.minecraft.world.entity.Entity selected = phase.rows.get(entity.getId());
        if (selected == null) {
            return false;
        }
        return sameLogicalRow(phase, selected, entity);
    }

    /** Runs a pending owner body at the original host tick call site; false means host may tick. */
    public static boolean runPendingAtBody(net.minecraft.world.entity.Entity entity) {
        if (entity == null || !phaseActive) {
            return false;
        }
        long entryStartedAt = System.nanoTime();
        try {
            return runPendingAtBody0(entity);
        } finally {
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerEntryNanos(System.nanoTime() - entryStartedAt);
        }
    }

    private static boolean runPendingAtBody0(net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = phaseOf(entity);
        if (ownedByOldComponent(entity, phase)) {
            // An older unsettled component still owns this actor's read right: the host must not run
            // its update again. Close this tick's seat no-effect and skip; no new body runs here
            // (the Pre event already fired before the body call and was observed there).
            if (phase != null && phase.rows.get(entity.getId()) != null) {
                closeCompatSeat(entity, "old-obligation", true);
                phase.rows.remove(entity.getId());
                phase.slice.remove(entity.getId());
                phase.compat++;
            }
            return true;
        }
        net.minecraft.world.entity.Entity selected = phase == null ? null : phase.rows.get(entity.getId());
        if (selected == null || !sameLogicalRow((ServerLevel) entity.level(), selected, entity)) {
            return false;
        }
        Mob selectedMob = selected instanceof Mob m ? m : null;
        if (managedByCurrentComponent(entity, phase)) {
            // This tick's component holds the actor's read right: the host must never tick it. When
            // the real admission is not available (Pre-cancel, inactive, changed chain, refused
            // grant) the seat is closed no-effect here instead of falling through to a host tick
            // that would race the read lease.
            Slice managedSlice = phase.slice.get(entity.getId());
            boolean managedRest = managedSlice == Slice.REST && OwnerZoneAdmission.restSlice()
                && selected instanceof Villager;
            boolean managedDeclared = batchEnabled()
                && (managedSlice == Slice.WALK || managedRest);
            boolean managedCancelled = phase.preCanceledRows.contains(entity.getId())
                || phase.inactiveRows.contains(entity.getId())
                || phase.nativeSkips.containsKey(entity.getId());
            OwnerControlledWrite.Admission managedAdmission = null;
            if (!managedCancelled
                && EventChainAdmission.rowAdmissible(io.izzel.arclight.common.prts.kernel
                    .KernelModule.instance().ownerSyncListeners().admission())
                && admitsControlledBody(selected)
                && (managedSlice == Slice.WALK || managedRest)) {
                managedAdmission = OwnerControlledWrite.prepare(
                    currentPrepareContext(phase, (ServerLevel) entity.level()), entity);
            }
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            if (managedAdmission == null) {
                if (managedCancelled) {
                    // Genuine Pre-cancel / inactive / discard: no body, no effect, no fault.
                    closeCompatSeat(entity, "component-cancelled", managedDeclared);
                    return true;
                }
                // Prepared metadata only: no actor read and no worker was started (reads begin at
                // the tail after Pre), so a real-Pre-consumed row without an admission safely runs
                // its original host tick once. Close its declared seat no-effect first.
                closeCompatSeat(entity, "component-compat", managedDeclared);
                phase.compat++;
                return false;
            }
            DEFERRED.add(new DeferredRow(phase, (ServerLevel) entity.level(), selectedMob, entity,
                phase.hostSteps.getOrDefault(entity.getId(), 0L), managedRest, managedAdmission));
            DEFERRED_IDS.add(entity.getId());
            StageCounters.note("ownerBatchRowDeferred");
            return true;
        }
        net.minecraft.world.entity.Entity rowEntity = phase.rows.get(entity.getId());
        Mob mob = rowEntity instanceof Mob m ? m : null;
        Slice slice = phase.slice.get(entity.getId());
        if (slice == null) {
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            phase.fallback++;
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .beginLegacyPoiFallback(entity);
            noteExpectedPost(entity);
            return false;
        }
        boolean restRow = slice == Slice.REST && OwnerZoneAdmission.restSlice()
            && mob instanceof Villager;
        boolean declared = phase.batchEnabled && (slice == Slice.WALK || restRow);
        if (!EventChainAdmission.rowAdmissible(
            io.izzel.arclight.common.prts.kernel.KernelModule.instance()
                .ownerSyncListeners().admission())) {
            // A row whose update can raise a plugin event with listeners stays on the host: that
            // decision has to be taken before any owner effect, and an owner thread cannot dispatch
            // a listener chain. This is the existing compat bucket, not a new refusal code.
            closeCompatSeat(entity, "event-chain", declared);
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            phase.compat++;
            return false;
        }
        boolean villagerRow = mob instanceof Villager;
        if ((slice != Slice.WALK && !restRow) || !admitsControlledBody(rowEntity)) {
            // Every segment this row will declare (mob tick tail and server-ai-step prefix) must be
            // allowed, and the villager selectors must be empty; other rows keep the host tick in the
            // existing compat bucket.
            closeCompatSeat(entity, "segment", declared);
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            phase.compat++;
            return false;
        }
        if (phase.batchEnabled && (slice == Slice.WALK || restRow)) {
            OwnerControlledWrite.PrepareContext liveCtx =
                currentPrepareContext(phase, (ServerLevel) entity.level());
            OwnerControlledWrite.Admission admission =
                liveCtx == phase.prepareContext ? phase.preparedAdmissions.get(entity.getId()) : null;
            if (admission == null && liveCtx != null) {
                admission = OwnerControlledWrite.prepare(liveCtx, entity);
            }
            if (admission == null) {
                // Not admitted: the host keeps the original call at this very site, before any owner
                // effect. This is a compat row of this tick, not a re-run after a deferred body.
                closeCompatSeat(entity, "admission", true);
                phase.rows.remove(entity.getId());
                phase.slice.remove(entity.getId());
                phase.compat++;
                return false;
            }
            DeferredRow row = new DeferredRow(phase, (ServerLevel) entity.level(), mob, entity,
                phase.hostSteps.getOrDefault(entity.getId(), 0L), restRow, admission,
                phase.identities.get(entity.getId()));
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            DEFERRED.add(row);
            DEFERRED_IDS.add(entity.getId());
            StageCounters.note("ownerBatchRowDeferred");
            return true;
        }
        if (io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerCommitGate.read()
            .ready()) {
            // The chain is ready, so an owner body that has no reservation would be a native effect
            // the chain never judged. This row was not admitted into the controlled batch: keep the
            // original host call at this site instead of running a second kind of owner body.
            phase.rows.remove(entity.getId());
            phase.slice.remove(entity.getId());
            phase.compat++;
            return false;
        }
        phase.rows.remove(entity.getId());
        phase.slice.remove(entity.getId());
        long ownerScope = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.beginOwnerBodyScope(entity, poiIdentity(phase, entity));
        boolean fallbackHost = false;
        EntityUpdateProgramContext.begin(programIdentity(phase, entity));
        try {
            boolean executed;
            if (slice == Slice.WALK) {
                if (villagerRow) {
                    executed = RealEntityOwnerBody.runWalkOnServer((ServerLevel) entity.level(), (Villager) mob);
                } else if (mob != null) {
                    executed = RealEntityOwnerBody.runMobOnServer((ServerLevel) entity.level(), mob);
                } else {
                    executed = RealEntityOwnerBody.runEntityOnServer((ServerLevel) entity.level(), entity);
                }
            } else {
                if (!villagerRow) {
                    phase.compat++;
                    return false;
                }
                executed = RealEntityOwnerBody.runRestedOnServer((ServerLevel) entity.level(),
                    (Villager) mob);
            }
            if (executed) {
                phase.executed++;
                if (slice == Slice.WALK) {
                    phase.walkExecuted++;
                }
                RestOwnerWiring.noteSkip();
                traceHostSkip(phase, entity);
                io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                    .noteOwnerBodyExecuted(entity);
                noteExpectedPost(entity);
            } else {
                phase.fallback++;
                noteExpectedPost(entity);
                fallbackHost = true;
            }
            return executed;
        } catch (Throwable failure) {
            phase.terminal++;
            RestOwnerWiring.noteSkip();
            traceHostSkip(phase, entity);
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerBodyExecuted(entity);
            throw failure;
        } finally {
            EntityUpdateProgramContext.end();
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .endOwnerBodyScope(ownerScope);
            if (fallbackHost) {
                // The host body runs right after this return, so it keeps the legacy POI scope that
                // the pre-tick listener used to bind for it; the post event clears it.
                io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                    .beginLegacyPoiFallback(entity);
            }
        }
    }

    /** The one body of a deferred row, dispatched on the explicit slice and type branch. */
    static boolean runWalkBody(DeferredRow row) {
        if (row.rest()) {
            return RealEntityOwnerBody.runRestedOnServer(row.level(), row.villagerView());
        }
        if (row.villagerRow()) {
            return RealEntityOwnerBody.runWalkOnServer(row.level(), row.villagerView());
        }
        return row.mobRow()
            ? RealEntityOwnerBody.runMobOnServer(row.level(), row.mob())
            : RealEntityOwnerBody.runEntityOnServer(row.level(), row.entity());
    }

    /** The pre/post effect snapshot of a deferred row; non-villager entities capture shared fields. */
    static EntityEffectPayload.Snapshot captureRow(DeferredRow row) {
        if (row.villagerRow()) {
            return EntityEffectPayload.capture(row.villagerView());
        }
        return row.mobRow()
            ? EntityEffectPayload.captureShared(row.mob())
            : EntityEffectPayload.captureEntity(row.entity());
    }

    private static void dumpOwnerStacks() {
        Thread.getAllStackTraces().forEach((thread, stack) -> {
            boolean owner = thread.getName().startsWith(SharedRuntime.THREAD_PREFIX)
                || thread.getName().equals("Server thread");
            if (!owner) {
                return;
            }
            StringBuilder line = new StringBuilder("[PRTS] owner-batch stack " + thread.getName());
            for (StackTraceElement element : stack) {
                line.append(" <- ").append(element);
            }
            System.out.println(line);
        });
    }

    /** Whether the opt-in batch deferral is active via property or {@code entity-parallel}. */
    public static boolean batchEnabled() {
        return Boolean.getBoolean(BATCH_PROPERTY)
            || io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityParallel();
    }

    /** Whether deferred bodies may overlap on several workers; off keeps one body in flight. */
    private static boolean parallelBatches() {
        return Boolean.getBoolean(BATCH_PARALLEL_PROPERTY)
            || io.izzel.arclight.common.prts.kernel.config.KernelSettings.entityParallel();
    }

    /** Whether this row's body was deferred to the end of the level pass. */
    public static boolean isDeferred(net.minecraft.world.entity.Entity entity) {
        return entity != null && DEFERRED_IDS.contains(entity.getId());
    }

    /** Binds the platform Post replay the deferred rows need; a process that binds nothing keeps the host path. */
    public static void setPostReplay(java.util.function.Consumer<net.minecraft.world.entity.Entity> replay) {
        postReplay = replay;
    }

    /** Binds optional worker-local EntityTickEvent.Pre execution so ASM-verified stateless
     * Pre listeners run directly on worker threads while host-only Pre listeners stay on host. */
    public static void setWorkerPreDispatcher(
            java.util.function.Predicate<net.minecraft.world.entity.Entity> workerDispatcher,
            java.util.function.Predicate<net.minecraft.world.entity.Entity> hostOnlyPre,
            java.util.function.BooleanSupplier hostPreRequired) {
        workerPreDispatcher = workerDispatcher;
        hostOnlyPreDispatcher = hostOnlyPre;
        hostPreRequiredCheck = hostPreRequired;
    }

    /** Binds optional worker-local EntityTickEvent.Post execution so ASM-verified stateless
     * listeners run directly on worker threads while host-only listeners remain on server thread. */
    public static void setWorkerPostDispatcher(
            java.util.function.Consumer<net.minecraft.world.entity.Entity> workerDispatcher,
            java.util.function.Consumer<net.minecraft.world.entity.Entity> hostOnlyReplay,
            java.util.function.BooleanSupplier hostPostRequired) {
        workerPostDispatcher = workerDispatcher;
        hostOnlyPostReplay = hostOnlyReplay;
        hostPostRequiredCheck = hostPostRequired;
    }

    /** Optional solo-listener batch post hook allowing batch counter aggregation when no external
     * EntityTickEvent.Post listener is registered. */
    public static void setPostReplayBatch(java.util.function.BooleanSupplier isSolo,
                                          java.util.function.IntConsumer recordBatch) {
        soloPostCheck = isSolo;
        soloPostBatchRecorder = recordBatch;
    }

    /** Optional solo-listener batch Pre hook allowing host-loop fast deferral when no external
     * EntityTickEvent.Pre listener is registered. */
    public static void setPreBatch(java.util.function.BooleanSupplier isSolo,
                                   java.util.function.IntConsumer recordBatch) {
        soloPreCheck = isSolo;
        soloPreBatchRecorder = recordBatch;
    }

    /** Binds the platform Pre event dispatcher returning true when the entity tick is not canceled. */
    public static void setPreDispatcher(
            java.util.function.Predicate<net.minecraft.world.entity.Entity> dispatcher) {
        preDispatcher = dispatcher;
    }

    static boolean isSoloPreListener() {
        java.util.function.BooleanSupplier preCheck = soloPreCheck;
        return preCheck != null && preCheck.getAsBoolean();
    }

    static boolean isSoloPostListener() {
        java.util.function.BooleanSupplier postCheck = soloPostCheck;
        return postCheck != null && postCheck.getAsBoolean();
    }

    static boolean hasPreAndPostDispatchers() {
        return preDispatcher != null && postReplay != null;
    }

    static boolean dispatchRegionBatchPreAllowed(net.minecraft.world.entity.Entity entity) {
        java.util.function.Predicate<net.minecraft.world.entity.Entity> dispatcher = preDispatcher;
        return dispatcher != null && dispatcher.test(entity);
    }

    static boolean hasHostPreListeners() {
        java.util.function.BooleanSupplier check = hostPreRequiredCheck;
        return check == null || check.getAsBoolean();
    }

    static boolean hasWorkerPreDispatcher() {
        return workerPreDispatcher != null;
    }

    static boolean dispatchRegionBatchHostOnlyPreAllowed(net.minecraft.world.entity.Entity entity) {
        java.util.function.Predicate<net.minecraft.world.entity.Entity> hostOnly = hostOnlyPreDispatcher;
        if (hostOnly != null) {
            return hostOnly.test(entity);
        }
        return dispatchRegionBatchPreAllowed(entity);
    }

    static boolean dispatchWorkerPreAllowed(net.minecraft.world.entity.Entity entity) {
        java.util.function.Predicate<net.minecraft.world.entity.Entity> worker = workerPreDispatcher;
        return worker == null || worker.test(entity);
    }

    static void dispatchRegionBatchPost(net.minecraft.world.entity.Entity entity) {
        java.util.function.Consumer<net.minecraft.world.entity.Entity> replay = postReplay;
        if (replay != null) {
            replay.accept(entity);
        }
    }

    static void dispatchRegionBatchHostOnlyPost(net.minecraft.world.entity.Entity entity) {
        java.util.function.Consumer<net.minecraft.world.entity.Entity> replay = hostOnlyPostReplay;
        if (replay != null) {
            replay.accept(entity);
        } else {
            dispatchRegionBatchPost(entity);
        }
    }

    static boolean dispatchWorkerPost(net.minecraft.world.entity.Entity entity) {
        java.util.function.Consumer<net.minecraft.world.entity.Entity> dispatcher = workerPostDispatcher;
        if (dispatcher != null) {
            dispatcher.accept(entity);
            return true;
        }
        return false;
    }

    /** Binds an optional per-entity predicate indicating whether host-serial Post replay is needed. */
    public static void setEntityHostPostFilter(
            java.util.function.Predicate<net.minecraft.world.entity.Entity> filter) {
        entityHostPostFilter = filter;
    }

    static boolean hasEntityHostPostFilter() {
        return entityHostPostFilter != null;
    }

    static boolean entityNeedsHostPost(net.minecraft.world.entity.Entity entity) {
        java.util.function.Predicate<net.minecraft.world.entity.Entity> filter = entityHostPostFilter;
        if (filter != null) {
            return filter.test(entity);
        }
        return hasHostPostListeners();
    }

    static boolean hasHostPostListeners() {
        java.util.function.BooleanSupplier check = hostPostRequiredCheck;
        return check == null || check.getAsBoolean();
    }

    static void recordRegionBatchPostCount(int count) {
        java.util.function.IntConsumer recorder = soloPostBatchRecorder;
        if (recorder != null && count > 0) {
            recorder.accept(count);
        }
    }

    /** Whether the current tick and world satisfy all safety gates for region-batched entity
     * execution (either sole Pre/Post listeners or bound platform Pre/Post dispatchers, full owner
     * gate enabled, no isolated/retained obligations, no diagnostic trace or ownership capture). */
    static boolean isFastRegionBatchSafe(ServerLevel level) {
        if (level == null || level.getClass() != ServerLevel.class
            || level.tickRateManager().isFrozen()
            || !EntityRowOwnershipWindow.enabled()
            || !batchEnabled()
            || io.izzel.arclight.common.prts.kernel.commit.UpdateIdentityTrace.on()
            || io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership.live()
            || io.izzel.arclight.common.prts.support.PrtsHostTickCalls.ARMED) {
            return false;
        }
        if (NativeEntityPump.hasPendingComponents() || NativeEntityPump.hasRetainedObligations()) {
            return false;
        }
        var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (module == null || module.owners().hasEntityBatchBlockingIsolation(dimensionKey(level))) {
            return false;
        }
        // RegionEntityBatchRuntime workers hold OwnerUnitPermit (eventShape=true), so any Bukkit
        // plugin listener triggered off-thread is relayed synchronously to the primary server
        // thread via OwnerHostEventDispatch while the wave loop services host channels.
        boolean eventAdmitted = OwnerFullGate.fullEnabled(module.ownerSyncListeners().admission())
            || OwnerHostEventDispatch.hasBoundHostThread();
        if (!eventAdmitted) {
            return false;
        }
        return (isSoloPreListener() && isSoloPostListener()) || hasPreAndPostDispatchers();
    }

    static boolean areRegionBatchSegmentsAdmitted() {
        return EntityUpdateSegmentPolicy.admitsWorker(DECLARED_SEGMENTS)
            && ServerAiStepPrefixProgram.segmentAdmitted();
    }

    static boolean admitsRegionBatchEntity(net.minecraft.world.entity.Entity entity) {
        return admitsControlledBody(entity);
    }

    static void recordRegionBatchPreCount(int count) {
        java.util.function.IntConsumer recorder = soloPreBatchRecorder;
        if (recorder != null && count > 0) {
            recorder.accept(count);
        }
    }

    public static Object beginFastDeferHostLoop(ServerLevel level) {
        if (!phaseActive || level == null) {
            return null;
        }
        LevelPhase phase = activeSingleLevel == level ? activeSinglePhase
            : PENDING.get(dimensionKey(level));
        if (phase == null || !phase.batchEnabled || phase.prepareContext == null
            || phase.component != null || phase.rows.isEmpty()) {
            return null;
        }
        if (NativeEntityPump.hasPendingComponents() || NativeEntityPump.hasRetainedObligations()) {
            return null;
        }
        var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (module == null || module.owners().hasEntityBatchBlockingIsolation(dimensionKey(level))
            || !EventChainAdmission.rowAdmissible(module.ownerSyncListeners().admission())) {
            return null;
        }
        java.util.function.BooleanSupplier preCheck = soloPreCheck;
        if (preCheck == null || soloPreBatchRecorder == null || !preCheck.getAsBoolean()) {
            return null;
        }
        if (!OwnerControlledWrite.contextCurrent(phase.prepareContext)) {
            return null;
        }
        if (level.tickRateManager().isFrozen()) {
            return null;
        }
        if (io.izzel.arclight.common.prts.support.PrtsHostTickCalls.ARMED
            || UpdateIdentityTrace.on()
            || io.izzel.arclight.common.prts.kernel.config.KernelSettings.selfTimers()
            || io.izzel.arclight.common.prts.support.PrtsEntityRescope.timed()
            || io.izzel.arclight.common.prts.support.PrtsEntityCapability.timed()) {
            return null;
        }
        return phase;
    }

    /** Fast-defers one pre-admitted entity from the host EntityTickList loop, preserving despawn,
     * oldPos/tickCount advancement, and preSeen accounting. Returns false for any row that must
     * run the vanilla host loop consumer instead. */
    public static boolean tryFastDeferHostTick(Object token, net.minecraft.world.entity.Entity entity) {
        if (entity == null || entity.isRemoved() || entity.isPassenger()) {
            return false;
        }
        if (entity.isVehicle() && (!EntityAdmissionPolicy.tier3Enabled() || hasCompatPassenger(entity))) {
            return false;
        }
        LevelPhase phase = (LevelPhase) token;
        var module = io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (module != null && module.owners().hasAnyIsolated() && ownedByOldComponent(entity, phase)) {
            return false;
        }
        int id = entity.getId();
        net.minecraft.world.entity.Entity rowEntity = phase.rows.get(id);
        if (rowEntity != entity || entity.level() != phase.level) {
            return false;
        }
        Mob mob = entity instanceof Mob m ? m : null;
        Slice slice = phase.slice.get(id);
        boolean restRow = slice == Slice.REST && OwnerZoneAdmission.restSlice()
            && mob instanceof Villager;
        if (slice != Slice.WALK && !restRow) {
            return false;
        }
        if (!phase.preAdmittedControlled.contains(id)) {
            return false;
        }
        OwnerControlledWrite.Admission admission = phase.preparedAdmissions.get(id);
        if (admission == null) {
            return false;
        }
        RowIdentity identity = phase.identities.get(id);
        if (identity == null || entity.tickCount != identity.updateTick()) {
            return false;
        }
        // preAdmittedControlled rows already passed hostWouldRunFullBody(ActivationRange.checkIfActive)
        // in captureDueSnapshotParallel on this same tick.
        entity.checkDespawn();
        if (entity.isRemoved()) {
            return false;
        }
        entity.setOldPosAndRot();
        entity.tickCount++;
        if (phase.preSeenRows.add(id)) {
            phase.preSeen++;
        }
        phase.rows.remove(id);
        phase.slice.remove(id);
        DEFERRED.add(new DeferredRow(phase, phase.level, mob, entity,
            phase.hostSteps.getOrDefault(id, 0L), restRow, admission, identity));
        DEFERRED_IDS.add(id);
        return true;
    }

    /** Records aggregated Pre and entry timing counters after a fast-defer host loop completes. */
    public static void finishFastDeferHostLoop(Object token, int fastCount, long startedAtNanos) {
        if (fastCount <= 0) {
            return;
        }
        java.util.function.IntConsumer recorder = soloPreBatchRecorder;
        if (recorder != null) {
            recorder.accept(fastCount);
        }
        StageCounters.add("ownerBatchRowDeferred", fastCount);
        io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
            .noteOwnerEntryNanos(System.nanoTime() - startedAtNanos);
    }

    /** The POI identity of one selected row, captured on the server thread. A row without a
     * frozen identity stays unbound and may only observe; it never holds across ticks. */
    static io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership.PoiIdentity
    poiIdentity(LevelPhase phase, net.minecraft.world.entity.Entity entity) {
        RowIdentity identity = phase == null ? null : phase.identities.get(entity.getId());
        if (identity == null) {
            return io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                .EntityTickOwnership.PoiIdentity.unbound();
        }
        return new io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.PoiIdentity(identity.generation(), identity.updateTick(),
                identity.updateTick() + 1L);
    }

    /** One begun row whose body is on a worker: the persistent record and the deadline its owner
     * finish waits for. */
    private record WindowSlot(OwnerControlledExecution record, DeferredRow row,
                              long deadlineNanos, long controlNanos, long dispatchNanos) {
    }

    /** Runs one begun row's real body on a worker through the existing cohort, then writes its
     * terminal on the owner thread after the body answered. The begun ticket and the worker answer
     * live in one persistent record until the owner finish or fault ends it; a worker future being
     * done only ends the body node. */
    private static boolean runControlledWorkerRow(SharedRuntime runtime, DeferredRow row,
                                                  OwnerControlledWrite.Admission admission,
                                                  WorkAccount account, boolean replay) {
        WindowSlot slot = beginControlledRow(runtime, row, admission, account);
        if (slot == null) {
            return false;
        }
        OwnerControlledExecution record = slot.record();
        MinecraftServer server = row.level().getServer();
        boolean answered = false;
        try {
            while (!record.handle.future().isDone() && System.nanoTime() < slot.deadlineNanos()) {
                OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                drainHostQueue(server);
                Thread.yield();
            }
            answered = record.handle.future().isDone();
        } finally {
            OwnerControlledExecution.doneWaiting();
            if (answered) {
                record.endOwnerWait();
            } else {
                record.handOverOwnerWait();
            }
        }
        if (!answered) {
            record.witness.cancel();
            row.phase().terminal++;
            throw new IllegalStateException(
                "controlled entity write did not answer before its deadline");
        }
        return completeControlledExecution(record, replay);
    }

    /** Takes the reservation and the start of one row and dispatches its body; null means the row
     * was refused before any effect and already counted. The owner thread owns every terminal of a
     * returned record until it hands the record to {@link #completeControlledExecution}: the
     * late-completion path must not write it first, or a body window could write a later seat's line
     * before an earlier one. */
    private static WindowSlot beginControlledRow(SharedRuntime runtime, DeferredRow row,
                                                 OwnerControlledWrite.Admission admission,
                                                 WorkAccount account) {
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
            admission.controller();
        long controlStartedAt = System.nanoTime();
        io.izzel.arclight.common.prts.kernel.commit.CommitController.BeginResult begin =
            controller.beginControl(admission.request());
        long controlNanos = System.nanoTime() - controlStartedAt;
        if (!begin.admitted()) {
            noteBeginRefusal(row, begin);
            return null;
        }
        return dispatchControlledRow(runtime, row, admission, begin.ticket(), controlNanos, account);
    }

    /** Begins one fill of the window: the run is reserved together and every admitted row is
     * dispatched on its own, so a body starts as soon as its seat is begun. The list carries null
     * entries for the rows refused before any effect, in row order. */
    private static List<WindowSlot> beginControlledRows(SharedRuntime runtime, List<DeferredRow> rows,
                                                        Map<DeferredRow, OwnerControlledWrite.Admission> admissions,
                                                        WorkAccount account, int begin, int end) {
        List<io.izzel.arclight.common.prts.kernel.commit.CommitTicket.ReserveRequest> requests =
            new ArrayList<>(end - begin);
        for (int index = begin; index < end; index++) {
            DeferredRow row = rows.get(index);
            StageCounters.note("ownerBatchBody");
            requests.add(admissions.get(row).request());
        }
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
            admissions.get(rows.get(begin)).controller();
        long controlStartedAt = System.nanoTime();
        boolean sameController = true;
        for (int index = begin + 1; index < end; index++) {
            if (admissions.get(rows.get(index)).controller() != controller) {
                sameController = false;
                break;
            }
        }
        List<io.izzel.arclight.common.prts.kernel.commit.CommitController.BeginResult> begins;
        if (sameController) {
            begins = controller.beginControlBatch(requests);
        } else {
            begins = new ArrayList<>(end - begin);
            for (int index = begin; index < end; index++) {
                OwnerControlledWrite.Admission admission = admissions.get(rows.get(index));
                begins.add(admission.controller().beginControl(admission.request()));
            }
        }
        long controlNanos = System.nanoTime() - controlStartedAt;
        List<WindowSlot> slots = new ArrayList<>(end - begin);
        for (int index = begin; index < end; index++) {
            DeferredRow row = rows.get(index);
            OwnerControlledWrite.Admission admission = admissions.get(row);
            io.izzel.arclight.common.prts.kernel.commit.CommitController.BeginResult result =
                begins.get(index - begin);
            if (!result.admitted()) {
                noteBeginRefusal(row, result);
                slots.add(null);
                continue;
            }
            slots.add(dispatchControlledRow(runtime, row, admission, result.ticket(),
                index == begin ? controlNanos : 0L, account));
        }
        return slots;
    }

    static void noteBeginRefusal(DeferredRow row,
            io.izzel.arclight.common.prts.kernel.commit.CommitController.BeginResult begin) {
        if (trace()) {
            System.out.println("[PRTS] controlled-begin-refused code=" + begin.code()
                + " diag=" + begin.diagnostic());
        }
        if (begin.code() == io.izzel.arclight.common.prts.kernel.codes.RejectCode
            .QUEUE_CAP_EXCEEDED) {
            OwnerScale.noteRefusedCapacity();
        }
        notePreEffectRefusal(row);
    }

    /** Takes the worker dispatch of one begun row; null means the row was refused before any effect
     * and already counted. The owner thread owns every terminal of a returned record until it hands
     * the record to {@link #completeControlledExecution}. */
    private static WindowSlot dispatchControlledRow(SharedRuntime runtime, DeferredRow row,
                                                    OwnerControlledWrite.Admission admission,
                                                    io.izzel.arclight.common.prts.kernel.commit.CommitTicket ticket,
                                                    long controlNanos, WorkAccount account) {
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
            admission.controller();
        WorkerPool pool = runtime.pool();
        if (pool == null || !pool.accepting()) {
            abandonPreEffect(ticket, controller, "pool-unavailable");
            notePreEffectRefusal(row);
            return null;
        }
        OwnerControlledExecution record = new OwnerControlledExecution(row, admission, ticket);
        // The coordinator pre-binds the prefix collector to this ticket's exact effect slot before
        // the body runs; the body then only grows that slot through the store's own monitor.
        record.bindPoiCapacity();
        String worldId = dimensionKey(row.level());
        String bodyKey = "entity-control:" + ticket.ticketId() + ":body";
        long bodyId = 1L;
        io.izzel.arclight.common.prts.kernel.jobs.JobGraph.Node node =
            new io.izzel.arclight.common.prts.kernel.jobs.JobGraph.Node(bodyId,
                bodyKey, bodyId, worldId, bodyKey, 0, List.of(), List.of(), 0, "", "",
                List.of(), List.of(), List.of(),
                io.izzel.arclight.common.prts.kernel.shares.ShareClass.ENTITY,
                io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration.SiteClass.PARALLEL,
                0, 1, false, ticket.position(), row.phase().tick);
        OwnerControlledExecution.waiting(record);
        long dispatchStartedAt = System.nanoTime();
        WorkerPool.GenericHandle handle;
        try {
            var executor = runtime.executor();
            if (executor == null) {
                throw new IllegalStateException("the shared owner executor is unavailable");
            }
            handle = executor.executeSingle(node, row.phase().tick,
                ticket.planSequence(), () -> runControlledWorkerBody(record));
        } catch (RuntimeException | Error rejected) {
            OwnerControlledExecution.doneWaiting();
            record.endOwnerWait();
            try {
                abandonPreEffect(ticket, controller, "cohort-refused");
            } catch (IllegalStateException invariant) {
                invariant.addSuppressed(rejected);
                throw invariant;
            }
            notePreEffectRefusal(row);
            return null;
        }
        long dispatchNanos = System.nanoTime() - dispatchStartedAt;
        record.handle = handle;
        if (record.handle == null) {
            OwnerControlledExecution.doneWaiting();
            record.endOwnerWait();
            record.stage = OwnerControlledExecution.Stage.ABANDONED;
            abandonPreEffect(ticket, controller, "dispatch-refused");
            notePreEffectRefusal(row);
            return null;
        }
        OwnerControlledExecution.register(record);
        traceTicket(row, ticket);
        long deadline = System.nanoTime()
            + java.util.concurrent.TimeUnit.SECONDS.toNanos(5L);
        return new WindowSlot(record, row, deadline, controlNanos, dispatchNanos);
    }

    /** Runs one batch as a bounded window of worker bodies under one commit order: every row is
     * begun in seat order on the owner thread, its whole body runs on a worker, and every terminal,
     * consume and host Post is written in the same seat order. A later begin overlaps an earlier body;
     * a later terminal never does. Rows that cannot pass the existing gates stay compat rows and are
     * never re-run here. */
    private static boolean runWindowedDeferred(SharedRuntime runtime, List<DeferredRow> rows,
                                               Map<DeferredRow, OwnerControlledWrite.Admission> admissions,
                                               WorkAccount account) {
        long startedAt = System.nanoTime();
        WorkerPool pool = runtime.pool();
        int window = OwnerScale.window(pool == null ? 0 : pool.count(),
            pool == null ? 0 : pool.spec().queueCap());
        int count = rows.size();
        // Every body of this window draws from its row's keyed stream; create all of them on this
        // thread first so the workers only read the table while they run.
        for (DeferredRow row : rows) {
            if (row.level().getRandom() instanceof OwnerSharedRandomSource shared) {
                shared.prepareOwnerRow(row.level(), row.entity(), "entity");
            }
        }
        LevelPhase phase = rows.get(0).phase();
        int executedBefore = phase.executed;
        MinecraftServer server = rows.get(0).level().getServer();
        java.util.ArrayDeque<WindowSlot> inFlight = new java.util.ArrayDeque<>(window);
        List<OwnerControlledExecution> finishBatch = new ArrayList<>();
        long pumpNanos = 0L;
        long readPumpNanos = 0L;
        long eventPumpNanos = 0L;
        long drainPumpNanos = 0L;
        long readCalls = 0L;
        long readServed = 0L;
        long beginNanos = 0L;
        long controlNanos = 0L;
        long dispatchNanos = 0L;
        long waitNanos = 0L;
        long finishNanos = 0L;
        int begun = 0;
        int finished = 0;
        int parallelBodies = 0;
        int parallelWaits = 0;
        boolean faulted = false;
        int batchGroup = Math.min(64, Math.max(1, window));
        int finishBatchCap = Math.min(64, Math.max(32, window));
        try {
            while (finished < count) {
                int room = window - inFlight.size();
                int group = Math.min(room, batchGroup);
                boolean fill = begun < count && room > 0 && (group >= batchGroup
                    || inFlight.isEmpty() || begun + group >= count);
                if (fill) {
                    int end = Math.min(count, begun + Math.max(1, group));
                    long beginStartedAt = System.nanoTime();
                    List<WindowSlot> slots = beginControlledRows(runtime, rows, admissions, account,
                        begun, end);
                    beginNanos += System.nanoTime() - beginStartedAt;
                    for (WindowSlot slot : slots) {
                        if (slot == null) {
                            faulted = true;
                            continue;
                        }
                        controlNanos += slot.controlNanos();
                        dispatchNanos += slot.dispatchNanos();
                        // The window owns this terminal from here: a worker that ends after its batch
                        // left must not write it, because only the seat order may write one.
                        OwnerControlledExecution.doneWaiting();
                        if (!inFlight.isEmpty()) {
                            parallelBodies++;
                        }
                        inFlight.addLast(slot);
                    }
                    begun = end;
                }
                WindowSlot head = inFlight.peekFirst();
                if (head == null) {
                    if (begun >= count) {
                        // Every row was refused before any effect: there is no terminal left to write.
                        break;
                    }
                    continue;
                }
                OwnerControlledExecution record = head.record();
                long waitStartedAt = System.nanoTime();
                while (!record.handle.future().isDone()) {
                    // Keep workers fed if a slow head leaves room in the window before blocking on it.
                    int waitRoom = window - inFlight.size();
                    if (begun < count && waitRoom > 0
                        && (waitRoom >= batchGroup || begun + waitRoom >= count)) {
                        int waitEnd = Math.min(count, begun + Math.min(waitRoom, batchGroup));
                        long refillStart = System.nanoTime();
                        List<WindowSlot> refillSlots = beginControlledRows(runtime, rows, admissions,
                            account, begun, waitEnd);
                        long refillElapsed = System.nanoTime() - refillStart;
                        beginNanos += refillElapsed;
                        waitStartedAt += refillElapsed;
                        for (WindowSlot slot : refillSlots) {
                            if (slot == null) {
                                faulted = true;
                                continue;
                            }
                            controlNanos += slot.controlNanos();
                            dispatchNanos += slot.dispatchNanos();
                            OwnerControlledExecution.doneWaiting();
                            parallelBodies++;
                            inFlight.addLast(slot);
                        }
                        begun = waitEnd;
                        continue;
                    }
                    long pumpStartedAt = System.nanoTime();
                    long readStartedAt = System.nanoTime();
                    readServed += OwnerReadDemand.service() ? 1L : 0L;
                    readCalls++;
                    long readEndedAt = System.nanoTime();
                    OwnerHostEventDispatch.service();
                    long eventEndedAt = System.nanoTime();
                    drainHostQueue(server);
                    long drainEndedAt = System.nanoTime();
                    readPumpNanos += readEndedAt - readStartedAt;
                    eventPumpNanos += eventEndedAt - readEndedAt;
                    drainPumpNanos += drainEndedAt - eventEndedAt;
                    pumpNanos += drainEndedAt - pumpStartedAt;
                    parallelWaits++;
                    if (System.nanoTime() > head.deadlineNanos()) {
                        record.witness.cancel();
                        head.row().phase().terminal++;
                        throw new IllegalStateException(
                            "controlled entity write did not answer before its deadline");
                    }
                    Thread.yield();
                }
                waitNanos += System.nanoTime() - waitStartedAt;
                // Drain every consecutive completed head in seat order into one batch settlement.
                while (finishBatch.size() < finishBatchCap) {
                    WindowSlot ready = inFlight.peekFirst();
                    if (ready == null || !ready.record().handle.future().isDone()) {
                        break;
                    }
                    inFlight.removeFirst();
                    finishBatch.add(ready.record());
                }
                long finishStartedAt = System.nanoTime();
                if (finishBatch.size() == 1) {
                    if (!completeControlledExecution(finishBatch.get(0), true)) {
                        faulted = true;
                    }
                } else {
                    if (!completeControlledExecutionBatch(finishBatch, true)) {
                        faulted = true;
                    }
                }
                finishNanos += System.nanoTime() - finishStartedAt;
                finished += finishBatch.size();
                finishBatch.clear();
            }
        } finally {
            OwnerControlledExecution.handOverPending(rows);
        }
        if (trace()) {
            System.out.println(OwnerScale.evidence(count, phase.selected,
                phase.executed - executedBefore, phase.compat, window, begun, parallelBodies,
                parallelWaits, pumpNanos, beginNanos, controlNanos, dispatchNanos, waitNanos,
                finishNanos, System.nanoTime() - startedAt));
            System.out.println("[PRTS] owner-pump readNanos=" + readPumpNanos + " eventNanos="
                + eventPumpNanos + " drainNanos=" + drainPumpNanos + " readCalls=" + readCalls
                + " readServed=" + readServed);
        }
        return faulted;
    }

    static void abandonPreEffect(io.izzel.arclight.common.prts.kernel.commit.CommitTicket ticket,
                                 io.izzel.arclight.common.prts.kernel.commit.CommitController controller,
                                 String reason) {
        if (!controller.abandonControl(ticket, reason)) {
            throw new IllegalStateException("pre-effect ticket could not be abandoned");
        }
    }

    static boolean notePreEffectRefusal(DeferredRow row) {
        if (row != null) {
            row.phase().terminal++;
            RestOwnerWiring.noteSkip();
            traceHostSkip(row.phase(), row.entity());
            disposeSeat(row.level(), row.entity(), "terminal");
        }
        return false;
    }

    /** Writes the owner terminal or transfers the unresolved obligation for one ended body. Called
     * once on the owner thread; late calls after the batch ended only finish/fault, never replay. */
    static boolean completeControlledExecution(OwnerControlledExecution record, boolean replay) {
        if (record == null) {
            return completeControlledExecution0(record, replay);
        }
        long commitStartedAt = System.nanoTime();
        try {
            return completeControlledExecution0(record, replay);
        } catch (RuntimeException | Error failure) {
            if (record.cleanupFailure != failure) {
                record.cleanupFailure = firstFailure(record.cleanupFailure, failure);
            }
            // A settlement that failed after the body may have written leaves the publication
            // right in place: keep it as an isolation, never silently drop it.
            isolatePublishingRight(record, failure);
            throw failure;
        } finally {
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerCommitNanos(System.nanoTime() - commitStartedAt);
        }
    }

    /** Transfers the ordinary row's retained publication right into an explicit isolation after a
     * failed settlement. Native rows settle their own lease, so only an owner-settled row moves. */
    private static void isolatePublishingRight(OwnerControlledExecution record, Throwable failure) {
        if (record == null || !record.ownerSettlesPublishing) {
            return;
        }
        record.ownerSettlesPublishing = false;
        OwnerBodyLease lease = record.publishingLease;
        record.publishingLease = null;
        if (lease == null) {
            return;
        }
        record.retainedLease = lease;
        try {
            lease.isolate();
        } catch (RuntimeException | Error isolationFailure) {
            if (isolationFailure != failure) {
                failure.addSuppressed(isolationFailure);
            }
        }
    }

    private static void bindReplay(OwnerControlledExecution record) {
        OwnerBodyLease lease = record.publishingLease;
        if (lease != null) {
            lease.bindForReplay();
        }
    }

    private static void unbindReplay(OwnerControlledExecution record) {
        OwnerBodyLease lease = record.publishingLease;
        if (lease != null) {
            lease.unbindForReplay();
        }
    }

    private static boolean completeControlledExecution0(OwnerControlledExecution record, boolean replay) {
        if (record == null || record.stage == OwnerControlledExecution.Stage.ABANDONED) {
            return true;
        }
        if (record.stage == OwnerControlledExecution.Stage.OWNER_DONE) {
            if (record.cleanupFailure != null) {
                throw new IllegalStateException("controlled entity publication remains unresolved",
                    record.cleanupFailure);
            }
            return true;
        }
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller = record.controller();
        io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome answered = record.outcome;
        Throwable nativeFailure = record.bodyFailure;
        Throwable cleanupFailure = record.cleanupFailure;
        if (answered == null) {
            if (!record.witness.effectPossible() && cleanupFailure == null) {
                if (controller.abandonControl(record.ticket, "body-not-entered")) {
                    record.stage = OwnerControlledExecution.Stage.ABANDONED;
                    // The body never took its effect, so its retained right is released here; a
                    // refused release must not hide the native cause that ended the body.
                    try {
                        record.settlePublishing();
                    } catch (RuntimeException | Error settleFailure) {
                        if (nativeFailure != null) {
                            nativeFailure.addSuppressed(settleFailure);
                        } else {
                            throw settleFailure;
                        }
                    }
                    OwnerControlledExecution.retire(record);
                    if (nativeFailure instanceof RuntimeException runtimeFailure) {
                        throw runtimeFailure;
                    }
                    if (nativeFailure instanceof Error errorFailure) {
                        throw errorFailure;
                    }
                    return true;
                }
            }
            answered = partialOutcome(record, "effect-unknown");
        }
        if (cleanupFailure != null
            && answered.terminal() != io.izzel.arclight.common.prts.kernel.commit.CommitTicket
                .Terminal.PARTIAL) {
            answered = partialOutcome(record, "cleanup-failed");
        }
        nativeFailure = firstFailure(record.bodyFailure, record.cleanupFailure);
        io.izzel.arclight.common.prts.kernel.commit.CommitController.SubmitResult result =
            controller.finishControl(record.ticket, answered);
        if (!result.admitted() && nativeFailure != null) {
            nativeFailure.addSuppressed(new IllegalStateException(
                "terminal-not-recorded:" + result.code() + "|" + result.diagnostic()));
        }
        if (result.admitted()) {
            record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
        }
        if (result.admitted()
            && (result.terminal() == io.izzel.arclight.common.prts.kernel.commit.CommitTicket
                .Terminal.FAILED
                || result.terminal() == io.izzel.arclight.common.prts.kernel.commit.CommitTicket
                .Terminal.PARTIAL)) {
            // A recorded failure terminal is the row's real end: it is counted, archived and never
            // replayed on the host. The native cause stays in the record/log; it is not thrown into
            // the server tick after the terminal exists.
            if (record.row != null) {
                record.row.phase().terminal++;
                RestOwnerWiring.noteSkip();
                traceHostSkip(record.row.phase(), record.row.entity());
            }
            if (nativeFailure != null) {
                logTerminalFault(record, result.terminal(), nativeFailure);
            }
            if (record.retainedLease == null) {
                if (!controller.consumePublished(record.ticket)) {
                    throw new IllegalStateException("controlled entity effect could not enter the published archive");
                }
            }
            EntityEffectPayload.dump(record.ticket.effectRef(),
                record.row == null ? -1L : record.row.phase().tick, record.effectRow);
            record.sideEffects = null;
            record.settlePublishing();
            OwnerControlledExecution.retire(record);
            return false;
        }
        if (nativeFailure != null) {
            if (nativeFailure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (nativeFailure instanceof Error errorFailure) {
                throw errorFailure;
            }
            throw new IllegalStateException("controlled entity body failed", nativeFailure);
        }
        if (!result.admitted()
            || result.terminal()
                != io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PUBLISHED) {
            throw new IllegalStateException("controlled entity write refused: "
                + result.code() + " " + result.diagnostic());
        }
        if (record.retainedLease != null) {
            throw new IllegalStateException("an isolated owner domain cannot publish a clean update");
        }
        flushSideEffects(record);
        if (replay) {
            // The worker thread already detached its scope; bind the exact retained credential so
            // the host Post's native setters borrow this token instead of minting a new right.
            bindReplay(record);
            try {
                replayDeferredRow(record.row);
            } finally {
                unbindReplay(record);
            }
        }
        if (!controller.consumePublished(record.ticket)) {
            throw new IllegalStateException("controlled entity effect could not enter the published archive");
        }
        EntityEffectPayload.dump(record.ticket.effectRef(),
            record.row == null ? -1L : record.row.phase().tick, record.effectRow);
        // The effect is now archived; only here is the publication right released.
        record.settlePublishing();
        OwnerControlledExecution.retire(record);
        return true;
    }

    private static void flushSideEffects(OwnerControlledExecution record) {
        OwnerWorkerSideEffects fx = record.sideEffects;
        if (fx != null) {
            record.sideEffects = null;
            fx.flushOnServerThread();
        }
    }

    private static void logTerminalFault(OwnerControlledExecution record,
                                         io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal terminal,
                                         Throwable failure) {
        StackTraceElement[] frames = failure.getStackTrace();
        StringBuilder top = new StringBuilder();
        int limit = Math.min(8, frames.length);
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                top.append(" <- ");
            }
            top.append(frames[i].getClassName()).append('#').append(frames[i].getMethodName())
                .append(':').append(frames[i].getLineNumber());
        }
        String entity = record.row == null || record.row.entity() == null
            ? "none" : record.row.entity().getClass().getSimpleName() + "#" + record.row.entity().getId();
        System.out.println("[PRTS] owner-terminal-fault terminal=" + terminal + " entity=" + entity
            + " isolated=" + (record.retainedLease != null) + " cause=" + failure.getClass().getName()
            + ": " + failure.getMessage() + " at=" + top);
    }

    /** Writes the terminals of one clean run in seat order with one controller call. A run with any
     * unfinished, failing or abandoned row falls back to the one-row path, so fault semantics do not
     * change with the batch. */
    static boolean completeControlledExecutionBatch(
            List<OwnerControlledExecution> records, boolean replay) {
        int count = records.size();
        if (count == 0) {
            return true;
        }
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
            records.get(0).controller();
        long commitStartedAt = System.nanoTime();
        java.util.function.BooleanSupplier soloCheck = soloPostCheck;
        java.util.function.IntConsumer soloRecorder = soloPostBatchRecorder;
        boolean soloPostFast = replay && postReplay != null && soloCheck != null
            && soloRecorder != null
            && !io.izzel.arclight.common.prts.support.PrtsHostTickCalls.ARMED
            && soloCheck.getAsBoolean();
        boolean poiEnabled = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.poiEnabled();
        boolean traceOn = UpdateIdentityTrace.on();
        boolean dumpOn = EntityEffectPayload.dumpEnabled();
        boolean allPublishedOutcome = count > 1;
        boolean allNoPortal = soloPostFast && !poiEnabled && !traceOn && !dumpOn;
        boolean borrowedLists = false;
        ArrayList<io.izzel.arclight.common.prts.kernel.commit.CommitTicket> finishTickets = null;
        ArrayList<io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome> finishOutcomes = null;
        if (allPublishedOutcome) {
            if (!finishListsInUse) {
                finishListsInUse = true;
                borrowedLists = true;
                finishTickets = REUSED_FINISH_TICKETS;
                finishOutcomes = REUSED_FINISH_OUTCOMES;
                finishTickets.clear();
                finishOutcomes.clear();
                finishTickets.ensureCapacity(count);
                finishOutcomes.ensureCapacity(count);
            } else {
                finishTickets = new ArrayList<>(count);
                finishOutcomes = new ArrayList<>(count);
            }
        }
        try {
            for (int i = 0; i < count; i++) {
                OwnerControlledExecution record = records.get(i);
                io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome out = record.outcome;
                if (record.controller() != controller || out == null
                    || record.bodyFailure != null || record.cleanupFailure != null
                    || record.stage == OwnerControlledExecution.Stage.OWNER_DONE
                    || record.stage == OwnerControlledExecution.Stage.ABANDONED) {
                    boolean answered = true;
                    Throwable rowFailure = null;
                    for (int r = 0; r < count; r++) {
                        try {
                            if (!completeControlledExecution(records.get(r), replay)) {
                                answered = false;
                            }
                        } catch (RuntimeException | Error failure) {
                            if (rowFailure == null) {
                                rowFailure = failure;
                            } else if (rowFailure != failure) {
                                rowFailure.addSuppressed(failure);
                            }
                            answered = false;
                        }
                    }
                    if (rowFailure instanceof RuntimeException runtimeFailure) {
                        throw runtimeFailure;
                    }
                    if (rowFailure instanceof Error errorFailure) {
                        throw errorFailure;
                    }
                    return answered;
                }
                if (allPublishedOutcome) {
                    if (out.terminal()
                        != io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PUBLISHED) {
                        allPublishedOutcome = false;
                    } else {
                        if (allNoPortal) {
                            boolean portal = record.entityClass != null
                                ? record.hasPortal : record.row.entity().portalProcess != null;
                            if (portal) {
                                allNoPortal = false;
                            }
                        }
                        finishTickets.add(record.ticket);
                        finishOutcomes.add(out);
                    }
                }
            }
            boolean canFuseConsume = allPublishedOutcome && allNoPortal;
            boolean fastAllPublished = allPublishedOutcome
                && controller.finishControlBatchPublished(finishTickets, finishOutcomes,
                    canFuseConsume);
            List<io.izzel.arclight.common.prts.kernel.commit.CommitController.SubmitResult> results = null;
            if (!fastAllPublished) {
                canFuseConsume = false;
                List<io.izzel.arclight.common.prts.kernel.commit.CommitController.Finish> finishes =
                    new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    OwnerControlledExecution record = records.get(i);
                    finishes.add(new io.izzel.arclight.common.prts.kernel.commit.CommitController.Finish(
                        record.ticket, record.outcome));
                }
                results = controller.finishControlBatch(finishes);
            }
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerCommitNanos(System.nanoTime() - commitStartedAt);
            boolean answered = true;
            Throwable settlementFailure = null;
            int replayedCount = 0;
            Class<?> lastSkippedClass = null;
            int lastSkippedCount = 0;
            if (fastAllPublished && canFuseConsume) {
                LevelPhase firstPhase = records.get(0).row.phase();
                EntityIdTables.FastEntityIdSet expSet = firstPhase.expectedPostRows;
                EntityIdTables.FastEntityIdSet seenSet = firstPhase.postSeenRows;
                int firstPhaseReplayed = 0;
                int firstPhaseSeen = 0;
                int firstPhaseDup = 0;
                boolean anySettleFailure = false;
                for (int index = 0; index < count; index++) {
                    OwnerControlledExecution record = records.get(index);
                    record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
                    DeferredRow row = record.row;
                    Class<?> entityClass = record.entityClass;
                    int id;
                    if (entityClass != null) {
                        id = record.entityId;
                    } else {
                        net.minecraft.world.entity.Entity entity = row.entity();
                        id = entity.getId();
                        entityClass = entity.getClass();
                    }
                    if (row.phase() == firstPhase) {
                        expSet.add(id);
                        if (seenSet.add(id)) {
                            firstPhaseSeen++;
                        } else {
                            firstPhaseDup++;
                        }
                        firstPhaseReplayed++;
                    } else {
                        LevelPhase other = row.phase();
                        other.executed++;
                        other.walkExecuted++;
                        other.expectedPostRows.add(id);
                        if (other.postSeenRows.add(id)) {
                            other.postSeen++;
                        } else {
                            other.postDuplicate++;
                        }
                    }
                    if (entityClass == lastSkippedClass) {
                        lastSkippedCount++;
                    } else {
                        if (lastSkippedCount > 0) {
                            io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                                .TakeoverWhitelist.noteOwnerSkippedBatch(
                                    lastSkippedClass, lastSkippedCount);
                        }
                        lastSkippedClass = entityClass;
                        lastSkippedCount = 1;
                    }
                    if (record.ownerSettlesPublishing) {
                        try {
                            flushSideEffects(record);
                            record.settlePublishing();
                        } catch (RuntimeException | Error failure) {
                            anySettleFailure = true;
                            if (record.cleanupFailure != failure) {
                                record.cleanupFailure = firstFailure(record.cleanupFailure, failure);
                            }
                            isolatePublishingRight(record, failure);
                            if (settlementFailure == null) {
                                settlementFailure = failure;
                            } else if (settlementFailure != failure) {
                                settlementFailure.addSuppressed(failure);
                            }
                            answered = false;
                        }
                    }
                }
                if (firstPhaseReplayed > 0) {
                    firstPhase.executed += firstPhaseReplayed;
                    firstPhase.walkExecuted += firstPhaseReplayed;
                    firstPhase.postSeen += firstPhaseSeen;
                    firstPhase.postDuplicate += firstPhaseDup;
                }
                if (lastSkippedCount > 0) {
                    io.izzel.arclight.common.prts.kernel.domain.entity.ownership.TakeoverWhitelist
                        .noteOwnerSkippedBatch(lastSkippedClass, lastSkippedCount);
                }
                soloRecorder.accept(count);
                RestOwnerWiring.noteSkips(count);
                io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                    .noteOwnerSkips(count);
                if (!anySettleFailure) {
                    OwnerControlledExecution.retireBatch(records);
                } else {
                    for (int i = 0; i < count; i++) {
                        OwnerControlledExecution.retire(records.get(i));
                    }
                }
                if (settlementFailure instanceof RuntimeException runtimeFailure) {
                    throw runtimeFailure;
                }
                if (settlementFailure instanceof Error errorFailure) {
                    throw errorFailure;
                }
                return answered;
            }
            List<OwnerControlledExecution> toConsumeRecords;
            List<io.izzel.arclight.common.prts.kernel.commit.CommitTicket> toConsumeTickets;
            if (fastAllPublished && soloPostFast && !poiEnabled && !traceOn) {
            LevelPhase firstPhase = records.get(0).row.phase();
            EntityIdTables.FastEntityIdSet expSet = firstPhase.expectedPostRows;
            EntityIdTables.FastEntityIdSet seenSet = firstPhase.postSeenRows;
            int firstPhaseReplayed = 0;
            int firstPhaseSeen = 0;
            int firstPhaseDup = 0;
            boolean anyPortalOrError = false;
            for (int index = 0; index < count; index++) {
                OwnerControlledExecution record = records.get(index);
                record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
                DeferredRow row = record.row;
                net.minecraft.world.entity.Entity entity = row.entity();
                if (entity.portalProcess != null) {
                    anyPortalOrError = true;
                    break;
                }
                int id = entity.getId();
                if (row.phase() == firstPhase) {
                    expSet.add(id);
                    if (seenSet.add(id)) {
                        firstPhaseSeen++;
                    } else {
                        firstPhaseDup++;
                    }
                    firstPhaseReplayed++;
                } else {
                    LevelPhase other = row.phase();
                    other.executed++;
                    other.walkExecuted++;
                    other.expectedPostRows.add(id);
                    if (other.postSeenRows.add(id)) {
                        other.postSeen++;
                    } else {
                        other.postDuplicate++;
                    }
                }
                replayedCount++;
                flushSideEffects(record);
                Class<?> entityClass = entity.getClass();
                if (entityClass == lastSkippedClass) {
                    lastSkippedCount++;
                } else {
                    if (lastSkippedCount > 0) {
                        io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                            .TakeoverWhitelist.noteOwnerSkippedBatch(
                                lastSkippedClass, lastSkippedCount);
                    }
                    lastSkippedClass = entityClass;
                    lastSkippedCount = 1;
                }
            }
            if (firstPhaseReplayed > 0) {
                firstPhase.executed += firstPhaseReplayed;
                firstPhase.walkExecuted += firstPhaseReplayed;
                firstPhase.postSeen += firstPhaseSeen;
                firstPhase.postDuplicate += firstPhaseDup;
            }
            if (!anyPortalOrError) {
                toConsumeRecords = records;
                toConsumeTickets = finishTickets;
            } else {
                toConsumeRecords = new ArrayList<>(count);
                toConsumeTickets = new ArrayList<>(count);
                for (int i = 0; i < replayedCount; i++) {
                    OwnerControlledExecution doneRec = records.get(i);
                    toConsumeRecords.add(doneRec);
                    toConsumeTickets.add(doneRec.ticket);
                }
                for (int index = replayedCount; index < count; index++) {
                    OwnerControlledExecution record = records.get(index);
                    try {
                        record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
                        boolean hasPortal = record.row.entity().portalProcess != null;
                        if (hasPortal) {
                            bindReplay(record);
                        }
                        try {
                            replayDeferredRowSoloFast(record.row, false, hasPortal, false);
                            replayedCount++;
                            Class<?> entityClass = record.row.entity().getClass();
                            if (entityClass == lastSkippedClass) {
                                lastSkippedCount++;
                            } else {
                                if (lastSkippedCount > 0) {
                                    io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                                        .TakeoverWhitelist.noteOwnerSkippedBatch(
                                            lastSkippedClass, lastSkippedCount);
                                }
                                lastSkippedClass = entityClass;
                                lastSkippedCount = 1;
                            }
                        } finally {
                            if (hasPortal) {
                                unbindReplay(record);
                            }
                        }
                        toConsumeRecords.add(record);
                        toConsumeTickets.add(record.ticket);
                    } catch (RuntimeException | Error failure) {
                        if (record.cleanupFailure != failure) {
                            record.cleanupFailure = firstFailure(record.cleanupFailure, failure);
                        }
                        isolatePublishingRight(record, failure);
                        if (settlementFailure == null) {
                            settlementFailure = failure;
                        } else if (settlementFailure != failure) {
                            settlementFailure.addSuppressed(failure);
                        }
                        answered = false;
                    }
                }
            }
        } else {
        toConsumeRecords = new ArrayList<>(count);
        toConsumeTickets = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            OwnerControlledExecution record = records.get(index);
            // One record's settlement failure must not strand the later terminals: every record is
            // still archived/isolated and retired, and the first failure travels out afterwards.
            try {
                if (fastAllPublished) {
                    record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
                } else {
                    io.izzel.arclight.common.prts.kernel.commit.CommitController.SubmitResult result =
                        results.get(index);
                    if (result.admitted()) {
                        record.stage = OwnerControlledExecution.Stage.OWNER_DONE;
                    }
                    if (result.admitted() && (result.terminal()
                        == io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.FAILED
                        || result.terminal()
                        == io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PARTIAL)) {
                        if (record.row != null) {
                            record.row.phase().terminal++;
                            RestOwnerWiring.noteSkip();
                            traceHostSkip(record.row.phase(), record.row.entity());
                        }
                        toConsumeRecords.add(record);
                        toConsumeTickets.add(record.ticket);
                        record.sideEffects = null;
                        answered = false;
                        continue;
                    }
                    if (!result.admitted() || result.terminal()
                        != io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PUBLISHED) {
                        throw new IllegalStateException("controlled entity write refused: "
                            + result.code() + " " + result.diagnostic());
                    }
                }
                flushSideEffects(record);
                if (replay) {
                    boolean hasPortal = record.row.entity().portalProcess != null;
                    boolean skipBind = soloPostFast && !hasPortal;
                    if (!skipBind) {
                        bindReplay(record);
                    }
                    try {
                        if (soloPostFast) {
                            replayDeferredRowSoloFast(record.row, poiEnabled, hasPortal, traceOn);
                        } else {
                            replayDeferredRow(record.row, true);
                        }
                        replayedCount++;
                        Class<?> entityClass = record.row.entity().getClass();
                        if (entityClass == lastSkippedClass) {
                            lastSkippedCount++;
                        } else {
                            if (lastSkippedCount > 0) {
                                io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                                    .TakeoverWhitelist.noteOwnerSkippedBatch(
                                        lastSkippedClass, lastSkippedCount);
                            }
                            lastSkippedClass = entityClass;
                            lastSkippedCount = 1;
                        }
                    } finally {
                        if (!skipBind) {
                            unbindReplay(record);
                        }
                    }
                }
                toConsumeRecords.add(record);
                toConsumeTickets.add(record.ticket);
            } catch (RuntimeException | Error failure) {
                if (record.cleanupFailure != failure) {
                    record.cleanupFailure = firstFailure(record.cleanupFailure, failure);
                }
                isolatePublishingRight(record, failure);
                if (settlementFailure == null) {
                    settlementFailure = failure;
                } else if (settlementFailure != failure) {
                    settlementFailure.addSuppressed(failure);
                }
                answered = false;
            }
        }
        }
        if (lastSkippedCount > 0) {
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.TakeoverWhitelist
                .noteOwnerSkippedBatch(lastSkippedClass, lastSkippedCount);
        }
        if (replayedCount > 0) {
            if (soloPostFast) {
                soloRecorder.accept(replayedCount);
            }
            RestOwnerWiring.noteSkips(replayedCount);
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerSkips(replayedCount);
        }
        if (!toConsumeTickets.isEmpty()) {
            boolean[] consumed = controller.consumePublishedBatch(toConsumeTickets);
            int consumeLen = toConsumeRecords.size();
            boolean anyFailure = false;
            for (int i = 0; i < consumeLen; i++) {
                OwnerControlledExecution record = toConsumeRecords.get(i);
                try {
                    if (!consumed[i]) {
                        throw new IllegalStateException(
                            "controlled entity effect could not enter the published archive");
                    }
                    if (dumpOn) {
                        EntityEffectPayload.dump(record.ticket.effectRef(),
                            record.row == null ? -1L : record.row.phase().tick, record.effectRow);
                    }
                    record.settlePublishing();
                } catch (RuntimeException | Error failure) {
                    anyFailure = true;
                    if (record.cleanupFailure != failure) {
                        record.cleanupFailure = firstFailure(record.cleanupFailure, failure);
                    }
                    isolatePublishingRight(record, failure);
                    if (settlementFailure == null) {
                        settlementFailure = failure;
                    } else if (settlementFailure != failure) {
                        settlementFailure.addSuppressed(failure);
                    }
                    answered = false;
                }
            }
            if (!anyFailure) {
                OwnerControlledExecution.retireBatch(toConsumeRecords);
            } else {
                for (int i = 0; i < consumeLen; i++) {
                    OwnerControlledExecution.retire(toConsumeRecords.get(i));
                }
            }
        }
        if (settlementFailure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (settlementFailure instanceof Error errorFailure) {
            throw errorFailure;
        }
        return answered;
        } finally {
            if (borrowedLists) {
                REUSED_FINISH_TICKETS.clear();
                REUSED_FINISH_OUTCOMES.clear();
                finishListsInUse = false;
            }
        }
    }

    private static Throwable firstFailure(Throwable body, Throwable cleanup) {
        if (body != null) {
            if (cleanup != null && cleanup != body) {
                body.addSuppressed(cleanup);
            }
            return body;
        }
        return cleanup;
    }

    private static io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome partialOutcome(
        OwnerControlledExecution record, String cause) {
        var rows = record.effectRow == null
            ? io.izzel.arclight.common.prts.kernel.commit.EffectStore
                .normalizedRows(record.admission.partial().rows())
            : List.of(record.effectRow);
        return new io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome(
            io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PARTIAL,
            "entity-tick", rows, 0, cause);
    }

    /** Runs a ticketed body and retains its object right when an effect or cleanup leaves unknown
     * state. Thread-local scopes always exit; the owner records the result after worker completion. */
    private static void runControlledWorkerBody(OwnerControlledExecution record) {
        OwnerBodyMarker.enter();
        try {
            runControlledWorkerBody0(record);
        } finally {
            OwnerBodyMarker.exit();
        }
    }

    private static void runControlledWorkerBody0(OwnerControlledExecution record) {
        record.stage = OwnerControlledExecution.Stage.BODY_RUNNING;
        DeferredRow row = record.row;
        try {
            if (record.witness.cancelled()) {
                throw new java.util.concurrent.CancellationException(
                    "controlled body cancelled before entry");
            }
            io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations.Entry entry =
                record.admission.entry();
            if (!record.ticket.batch().worldId().equals(entry.seat().worldId())
                || !record.ticket.batch().domainId().equals(entry.seat().domainId())
                || !record.ticket.batch().nodeKey().equals(entry.nodeKey())
                || record.ticket.identity().effectRef()
                    != record.admission.published().effectRef()) {
                throw new IllegalStateException("a worker ticket does not match its declaration");
            }
            OwnerUnitPermit.enter(dimensionKey(row.level()));
        } catch (Throwable failure) {
            record.bodyFailure = failure;
            record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
            record.scheduleLateCompletion();
            return;
        }
        EntityEffectPayload.PoiCapacityPrefixes.Collector priorPoi =
            EntityEffectPayload.PoiCapacityPrefixes.activate(record.poiCapacity);
        try {
            EntityUpdateProgramContext.begin(programIdentity(row.phase(), row.entity()));
            OwnerBodyLease lease = null;
            long scope = 0L;
            boolean scopeStarted = false;
            Throwable cleanup = null;
            try {
                lease = OwnerBodyLease.acquire(row.level(), row.entity(), row.phase().tick,
                    row.hostStep(), record.admission.entry().nodeKey());
                scope = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
                    .EntityTickOwnership.beginOwnerBodyScope(row.entity(),
                        poiIdentity(row.phase(), row.entity()));
                scopeStarted = true;
                record.stage = OwnerControlledExecution.Stage.EFFECT_ENTERED;
                record.witness.markEffectPossible();
                OwnerRandomContext.enter(row.level(), row.entity(), "entity");
                OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(row.entity(), null);
                EntityEffectPayload.Snapshot before = captureRow(row);
                boolean executed;
                try {
                    executed = runWalkBody(row);
                } finally {
                    record.sideEffects = OwnerWorkerSideEffects.unbind(priorFx);
                    OwnerRandomContext.exit();
                }
                String result = executed ? "PUBLISHED" : "FAILED";
                String changed = EntityEffectPayload.changedValues(before,
                    captureRow(row));
                record.effectRow = EntityEffectPayload.row(row.entity().getUUID(), result, changed,
                    record.poiTokens());
                record.outcome = executed
                    ? new io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome(
                        io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.PUBLISHED,
                        "entity-tick", List.of(record.effectRow), 1, "")
                    : new io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Outcome(
                        io.izzel.arclight.common.prts.kernel.commit.CommitTicket.Terminal.FAILED,
                        "entity-tick", List.of(record.effectRow), 0, "");
            } catch (Throwable failure) {
                record.bodyFailure = failure;
                if (record.effectRow == null) {
                    record.effectRow = EntityEffectPayload.row(row.entity().getUUID(), "PARTIAL",
                        "unverified", record.poiTokens());
                }
            } finally {
                OwnerBodyLease heldLease = lease;
                long heldScope = scope;
                boolean heldScopeStarted = scopeStarted;
                cleanup = OwnerControlledWorkerScope.closeSteps(null,
                    heldScopeStarted ? () -> io.izzel.arclight.common.prts.kernel.domain.entity
                        .ownership.EntityTickOwnership.endOwnerBodyScope(heldScope) : null,
                    OwnerUnitPermit::exit);
                boolean retain = record.witness.effectPossible()
                    && (record.bodyFailure != null || cleanup != null);
                cleanup = OwnerControlledWorkerScope.closeSteps(cleanup,
                    heldLease == null ? null : () -> {
                        if (retain) {
                            record.retainedLease = heldLease;
                            heldLease.isolate();
                        } else {
                            // A clean body keeps its installed right across the owner terminal, the
                            // host replay and the archive. The worker only detaches its thread scope;
                            // the owner releases it once the effect is archived, so a sweep, reset or
                            // world incarnation change cannot invalidate an in-flight publication.
                            record.publishingLease = heldLease;
                            record.ownerSettlesPublishing = true;
                            heldLease.detach();
                        }
                    });
                if (cleanup != null) {
                    record.cleanupFailure = cleanup;
                }
            }
        } finally {
            EntityEffectPayload.PoiCapacityPrefixes.restore(priorPoi);
            EntityUpdateProgramContext.end();
            record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
            if (!record.ownerWaiting) {
                // The batch already left this body: only then does the terminal/fault have to be
                // transferred through the host. While the owner still waits, its own completion
                // writes the terminal in seat order, so a per-body host callback would only make
                // every worker park on the host for nothing.
                record.scheduleLateCompletion();
            }
        }
    }

    private static Throwable append(Throwable base, Throwable extra) {
        base.addSuppressed(extra);
        return base;
    }

    /** A body that ended after its batch left can no longer replay host Post; it still writes the
     * terminal or transfers the fault on the owner thread, so the ticket is never left orphaned. */
    static void completeLateControlled(OwnerControlledExecution record) {
        if (record.ownerWaiting) {
            return;
        }
        List<OwnerControlledExecution> records = OwnerControlledExecution.pendingInOrder(record);
        if (records.isEmpty()) {
            records = List.of(record);
        }
        for (OwnerControlledExecution pending : records) {
            if (pending.settledIsolation()) {
                continue;
            }
            if ((pending.retainedLease != null || pending.cleanupFailure != null)
                && pending.stage == OwnerControlledExecution.Stage.OWNER_DONE) {
                break;
            }
            if (pending.ownerWaiting || (pending.handle != null && !pending.handle.future().isDone())
                || (pending.handle == null && pending.outcome == null && pending.bodyFailure == null
                && pending.stage != OwnerControlledExecution.Stage.BODY_RETURNED
                && pending.stage != OwnerControlledExecution.Stage.OWNER_DONE
                && pending.stage != OwnerControlledExecution.Stage.ABANDONED)) {
                break;
            }
            try {
                completeControlledExecution(pending, false);
            } catch (Throwable failure) {
                if (pending.stage != OwnerControlledExecution.Stage.OWNER_DONE
                    && pending.stage != OwnerControlledExecution.Stage.ABANDONED) {
                    break;
                }
            }
        }
    }

    private static void replayDeferredRowSoloFast(DeferredRow row, boolean poiEnabled,
                                                  boolean hasPortal, boolean traceOn) {
        LevelPhase phase = row.phase();
        net.minecraft.world.entity.Entity entity = row.entity();
        phase.executed++;
        phase.walkExecuted++;
        if (traceOn) {
            traceHostSkip(phase, entity);
        }
        int id = entity.getId();
        phase.expectedPostRows.add(id);
        StageCounters.note("ownerBatchPortal");
        if (hasPortal) {
            ((EntityBridge) entity).bridge$postTick();
        }
        StageCounters.note("ownerBatchPost");
        if (!phase.postSeenRows.add(id)) {
            phase.postDuplicate++;
            if (traceOn) {
                UpdateIdentityTrace.line("post", identityOf(phase, entity), "post=duplicate");
            }
        } else {
            phase.postSeen++;
            if (traceOn) {
                UpdateIdentityTrace.line("post", identityOf(phase, entity), "post=seen");
            }
        }
        if (poiEnabled) {
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .endLegacyPoiScope();
        }
    }

    private static void replayDeferredRow(DeferredRow row) {
        replayDeferredRow(row, false);
    }

    private static void replayDeferredRow(DeferredRow row, boolean batchedCounters) {
        row.phase().executed++;
        row.phase().walkExecuted++;
        if (!batchedCounters) {
            RestOwnerWiring.noteSkip();
        }
        traceHostSkip(row.phase(), row.entity());
        if (!batchedCounters) {
            io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .noteOwnerBodyExecuted(row.entity());
        }
        noteExpectedPost(row.phase(), row.entity());
        StageCounters.note("ownerBatchPortal");
        ((EntityBridge) row.entity()).bridge$postTick();
        java.util.function.Consumer<net.minecraft.world.entity.Entity> replay = postReplay;
        if (replay != null) {
            StageCounters.note("ownerBatchPost");
            replay.accept(row.entity());
        }
    }

    /** Waits for bodies a previous batch left in flight, servicing their host demand channels; false
     * while any of them is still running at the deadline. */
    /** Pumps both queued main-thread tasks and the Arclight main-thread queue while the owner waits.
     * The queue can hold work scheduled by worker bodies (AsyncCatcher BLOCK callbacks); leaving it
     * unpumped lets both sides time out. Null-safe because stop paths can call this without a server. */
    static void drainHostQueue(MinecraftServer server) {
        if (server == null) {
            return;
        }
        while (server.pollTask()) {
            // The owner thread keeps servicing the host while the worker body runs.
        }
        ((MinecraftServerBridge) server).bridge$drainQueuedTasks();
    }

    /** Binds the running server instance for host-thread support-queue draining without touching ArclightServer. */
    public static void bindHostServer(MinecraftServer server) {
        hostServer = server;
    }

    /** Drains only Arclight's synchronous worker Waitable queue while a parallel entity wave is in
     * flight, leaving server.pollTask() (RCON/console commands such as save-all or stop) until the
     * wave settles so commands never re-enter against prts$saveFence. */
    public static void drainWorkerSupportQueue(MinecraftServer server) {
        if (server != null) {
            hostServer = server;
            ((MinecraftServerBridge) server).bridge$drainQueuedTasks();
        }
    }

    /** Drains Arclight's synchronous AsyncCatcher/Waitable queue when invoked on the primary server
     * thread, preventing worker-to-host AB-BA deadlocks during parallel wave joins. */
    public static void drainWorkerSupportQueueIfHost() {
        MinecraftServer server = hostServer;
        if (server != null && Thread.currentThread() == server.getRunningThread()) {
            ((MinecraftServerBridge) server).bridge$drainQueuedTasks();
        }
    }

    private static boolean awaitInFlight(MinecraftServer server, long deadline) {
        if (OwnerControlledExecution.waitingOnThisThread()) {
            return false;
        }
        while ((!IN_FLIGHT.isEmpty() || OwnerControlledExecution.blocksNextBatch())
            && System.nanoTime() < deadline) {
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            drainHostQueue(server);
            IN_FLIGHT.removeIf(handle -> handle.future().isDone());
            if (!IN_FLIGHT.isEmpty()) {
                Thread.yield();
            }
        }
        IN_FLIGHT.removeIf(handle -> handle.future().isDone());
        return IN_FLIGHT.isEmpty() && !OwnerControlledExecution.blocksNextBatch();
    }

    /** Whether native reads or owner settlements still prevent shared runtime teardown. */
    public static boolean hasPendingNativeComponents() {
        return OwnerControlledExecution.anyPending() || NativeEntityPump.hasPendingComponents()
            || NativeEntityPump.hasRetainedObligations();
    }

    /** Waits for bodies a batch left in flight before the server stops and services their demand
     * channels; false while any of them is still running at the deadline. */
    public static boolean awaitInFlightOnStop(long waitMs) {
        NativeEntityPump.prepareStop();
        if (OwnerControlledExecution.waitingOnThisThread()) {
            return false;
        }
        long deadline = System.nanoTime()
            + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(waitMs);
        while ((!IN_FLIGHT.isEmpty() || OwnerControlledExecution.anyPending()
                || NativeEntityPump.hasPendingComponents())
            && !OwnerControlledExecution.hasIsolatedFault() && System.nanoTime() < deadline) {
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            NativeEntityPump.servicePending(null);
            IN_FLIGHT.removeIf(handle -> handle.future().isDone());
            if (!IN_FLIGHT.isEmpty()) {
                Thread.yield();
            }
        }
        IN_FLIGHT.removeIf(handle -> handle.future().isDone());
        return IN_FLIGHT.isEmpty() && !OwnerControlledExecution.anyPending()
            && !NativeEntityPump.hasPendingComponents()
            && !NativeEntityPump.hasRetainedObligations();
    }

    /** Runs every deferred walk row, parks the host once on them, then replays the host Post/portal
     * for each row that really executed. A failure is terminal: no replay and no host fallback after
     * the body was admitted. */
    public static void finishDeferred() {
        finishDeferred(null);
    }

    /** The level-aware tail: an async component of this level is drained without the legacy fence;
     * every other mode keeps the unchanged blocking tail. */
    public static void finishDeferred(ServerLevel level) {
        LevelPhase levelPhase = level == null ? null : PENDING.get(dimensionKey(level));
        NativeEntityPump.Component component = levelPhase == null ? null : levelPhase.component;
        boolean async = component != null
            && io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase.mode()
                == io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase
                    .Mode.PARALLEL;
        if (DEFERRED.isEmpty() && !async) {
            // A component started in an earlier tick can still owe its owner completion; service it
            // so the early return does not strand it across ticks.
            NativeEntityPump.servicePending(levelPhase == null ? null : levelPhase.level.getServer());
            return;
        }
        List<DeferredRow> rows = new ArrayList<>(DEFERRED);
        DEFERRED.clear();
        DEFERRED_IDS.clear();
        SharedRuntime runtime = SharedRuntime.shared();
        if (runtime.pool() == null && !runtime.open()) {
            throw new IllegalStateException("owner batch pool is unavailable");
        }
        if (!OwnerBodyLease.enabled() || !OwnerBodyLease.authorityEnabled()) {
            throw new IllegalStateException(
                "owner batch needs the admitted lease and the authority decision");
        }
        if (async) {
            MinecraftServer asyncServer = !rows.isEmpty() ? rows.get(0).level().getServer()
                : (levelPhase == null ? null : levelPhase.level.getServer());
            finishAsync(component, rows, asyncServer);
            return;
        }
        int count = rows.size();
        StageCounters.note("ownerBatchDeferred");
        MinecraftServer server = rows.get(0).level().getServer();
        long fenceDeadline = System.nanoTime()
            + java.util.concurrent.TimeUnit.SECONDS.toNanos(5L);
        if (!awaitInFlight(server, fenceDeadline)) {
            throw new IllegalStateException(
                "owner batch refuses to start while a previous body is still running");
        }
        OwnerCommitGate.Readiness readiness = OwnerCommitGate.read();
        if (!readiness.ready()) {
            throw new IllegalStateException(
                "owner batch needs a ready commit chain: " + readiness.reason());
        }
        WorkAccount account = SharedRuntime.shared().account();
        String batchKey = "owner-batch:"
            + rows.get(0).level().dimension().location() + ":" + rows.get(0).phase().tick
            + ":" + count;
        String batchUnit = WorkAccount.unitId(batchKey, 0L);
        if (!account.offer(new WorkAccount.Unit(batchUnit, batchKey,
            dimensionKey(rows.get(0).level()), batchKey))) {
            throw new IllegalStateException("owner batch unit was refused");
        }
        account.markReady(batchUnit);
        account.markRunning(batchUnit);
        // A body a previous batch left in flight has no terminal yet: no new controlled row may
        // start while its record still owns the ticket. Late completions are delivered on the host
        // queue, so the owner drains that queue before refusing the batch.
        OwnerHostEventDispatch.service();
        if (OwnerControlledExecution.blocksNextBatch()) {
            throw new IllegalStateException(
                "a previous controlled body still owns its terminal");
        }
        // The controlled rows are the only bodies this batch runs; a row the host already ended
        // (removed or discarded) closes its seat as a native no-effect terminal before any later
        // seat may start.
        disposeNativeCancelledRows(rows);
        io.izzel.arclight.common.prts.kernel.wiring.OwnerNativeCommitBinding binding =
            io.izzel.arclight.common.prts.kernel.wiring.OwnerNativeCommitBinding.instance();
        int rowCount = rows.size();
        java.util.List<DeferredRow> controlled = null;
        java.util.Map<DeferredRow, OwnerControlledWrite.Admission> admissions = ROW_ADMISSION_MAP;
        ServerLevel contextLevel = null;
        OwnerControlledWrite.PrepareContext prepareContext = null;
        boolean contextStillCurrent = false;
        if (rowCount > 0) {
            DeferredRow firstRow = rows.get(0);
            LevelPhase firstPhase = firstRow.phase();
            OwnerControlledWrite.PrepareContext firstCtx =
                firstPhase == null ? null : firstPhase.prepareContext;
            if (firstCtx != null && OwnerControlledWrite.contextCurrent(firstCtx)) {
                DeferredRow[] directSeats = new DeferredRow[rowCount];
                boolean directOk = true;
                for (int i = 0; i < rowCount; i++) {
                    DeferredRow row = rows.get(i);
                    OwnerControlledWrite.Admission adm = row.admission();
                    if (row.level() != firstRow.level() || adm == null) {
                        directOk = false;
                        break;
                    }
                    int seat = adm.entry().seat().position();
                    if (seat < 0 || seat >= rowCount || directSeats[seat] != null) {
                        directOk = false;
                        break;
                    }
                    directSeats[seat] = row;
                }
                if (directOk) {
                    controlled = java.util.Arrays.asList(directSeats);
                }
            }
        }
        if (controlled == null) {
            controlled = new java.util.ArrayList<>(rowCount);
            boolean alreadySorted = true;
            int prevSeat = Integer.MIN_VALUE;
            int maxSeat = -1;
            for (int i = 0; i < rowCount; i++) {
                DeferredRow row = rows.get(i);
                if (row.level() != contextLevel) {
                    contextLevel = row.level();
                    OwnerControlledWrite.PrepareContext phaseContext =
                        row.phase() == null ? null : row.phase().prepareContext;
                    if (phaseContext != null && OwnerControlledWrite.contextCurrent(phaseContext)) {
                        prepareContext = phaseContext;
                        contextStillCurrent = true;
                    } else {
                        prepareContext = OwnerControlledWrite.prepareContext(contextLevel);
                        contextStillCurrent = false;
                    }
                }
                OwnerControlledWrite.Admission admission =
                    (contextStillCurrent && row.admission() != null)
                        ? row.admission()
                        : OwnerControlledWrite.prepare(prepareContext, row.entity());
                if (admission == null) {
                    throw new IllegalStateException("owner row lost its frozen admission");
                }
                DeferredRow bound = row.admission() == admission ? row
                    : new DeferredRow(row.phase(), row.level(), row.mob(), row.entity(), row.hostStep(),
                        row.rest(), admission, row.identity());
                controlled.add(bound);
                int seat = admission.entry().seat().position();
                if (seat < prevSeat) {
                    alreadySorted = false;
                }
                if (seat > maxSeat) {
                    maxSeat = seat;
                }
                prevSeat = seat;
            }
            // The controller starts a place only after every earlier place of the same pair ended: the
            // frozen plan's own seat order is the order the side effects have to take.
            if (!alreadySorted) {
                int n = controlled.size();
                boolean placed = false;
                if (maxSeat >= 0 && maxSeat < n * 2) {
                    DeferredRow[] bySeat = new DeferredRow[maxSeat + 1];
                    boolean collision = false;
                    for (int i = 0; i < n; i++) {
                        DeferredRow r = controlled.get(i);
                        int s = r.admission().entry().seat().position();
                        if (s < 0 || bySeat[s] != null) {
                            collision = true;
                            break;
                        }
                        bySeat[s] = r;
                    }
                    if (!collision) {
                        if (maxSeat == n - 1) {
                            controlled = java.util.Arrays.asList(bySeat);
                        } else {
                            controlled.clear();
                            for (int s = 0; s <= maxSeat; s++) {
                                if (bySeat[s] != null) {
                                    controlled.add(bySeat[s]);
                                }
                            }
                        }
                        placed = true;
                    }
                }
                if (!placed) {
                    controlled.sort(java.util.Comparator.comparingInt(
                        row -> row.admission().entry().seat().position()));
                }
            }
        }
        boolean faulted = false;
        try {
            if (io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase
                .enabled()) {
                // The native slice keeps the same seats and the same tickets: each row's read node
                // ran in the wave and its whole body is applied on this thread in seat order. A row
                // without a staged search, or with a refused one, still runs its body here.
                NativeEntityPump.Outcome outcome =
                    NativeEntityPump.run(runtime, controlled, admissions);
                if (outcome == NativeEntityPump.Outcome.PENDING) {
                    boolean waiting = account.markWaitResult(batchUnit);
                    ServerAiStepPrefixProgram.onLevelWriterSettled(rows.getFirst().level(), failure ->
                        account.close(batchUnit, failure == null && waiting ? WorkAccount.Outcome.DONE
                            : WorkAccount.Outcome.PARTIAL_FAULT,
                            failure == null && waiting ? "batch-published" : "batch-terminal"));
                    if (!waiting) throw new IllegalStateException("the native batch did not enter wait result");
                    return;
                }
                if (outcome == NativeEntityPump.Outcome.FALLBACK) {
                    // The refused wave handed nothing: the same rows run their original bodies
                    // once, in seat order, through the existing controlled entry.
                    for (DeferredRow row : controlled) {
                        OwnerControlledWrite.Admission admission = admissions.get(row);
                        StageCounters.note("ownerBatchBody");
                        if (!runControlledWorkerRow(runtime, row, admission, account, true)) {
                            faulted = true;
                        }
                    }
                } else {
                    faulted = outcome == NativeEntityPump.Outcome.FAULTED;
                }
            } else if (OwnerScale.enabled()) {
                // Opt-in: the same seats and tickets, begun in seat order and finished in seat order,
                // with a bounded window of bodies on the pool between the two.
                faulted = runWindowedDeferred(runtime, controlled, admissions, account);
            } else {
                for (DeferredRow row : controlled) {
                    OwnerControlledWrite.Admission admission = admissions.get(row);
                    StageCounters.note("ownerBatchBody");
                    if (!runControlledWorkerRow(runtime, row, admission, account, true)) {
                        faulted = true;
                    }
                }
            }
        } catch (RuntimeException | Error failure) {
            account.close(batchUnit, WorkAccount.Outcome.PARTIAL_FAULT, "batch-terminal");
            throw failure;
        }
        account.close(batchUnit, faulted ? WorkAccount.Outcome.PARTIAL_FAULT
            : WorkAccount.Outcome.DONE, faulted ? "batch-terminal" : "batch-published");
    }


    /**
     * The async tail: dispose host-ended seats, prepare the real admission for each surviving row,
     * and drain the component's ready owner stages. It bypasses the legacy in-flight fence and the
     * global pending check (each world keeps its own component); a row that lost its admission is
     * closed without effect so a later seat is never blocked. It never fabricates a batch account:
     * the shared executor's per-node units carry the real logical update ordinal.
     */
    private static void finishAsync(NativeEntityPump.Component component, List<DeferredRow> rows,
                                    MinecraftServer server) {
        OwnerHostEventDispatch.service();
        disposeNativeCancelledRows(rows);
        java.util.List<DeferredRow> controlled = new java.util.ArrayList<>(rows.size());
        java.util.Map<DeferredRow, OwnerControlledWrite.Admission> admissions = ROW_ADMISSION_MAP;
        ServerLevel asyncContextLevel = null;
        OwnerControlledWrite.PrepareContext asyncPrepareContext = null;
        boolean asyncContextCurrent = false;
        boolean asyncAlreadySorted = true;
        int asyncPrevSeat = Integer.MIN_VALUE;
        int asyncMaxSeat = -1;
        for (int i = 0, rowCount = rows.size(); i < rowCount; i++) {
            DeferredRow row = rows.get(i);
            if (row.level() != asyncContextLevel) {
                asyncContextLevel = row.level();
                OwnerControlledWrite.PrepareContext phaseContext =
                    row.phase() == null ? null : row.phase().prepareContext;
                if (phaseContext != null && OwnerControlledWrite.contextCurrent(phaseContext)) {
                    asyncPrepareContext = phaseContext;
                    asyncContextCurrent = true;
                } else {
                    asyncPrepareContext = OwnerControlledWrite.prepareContext(asyncContextLevel);
                    asyncContextCurrent = false;
                }
            }
            OwnerControlledWrite.Admission admission =
                (asyncContextCurrent && row.admission() != null)
                    ? row.admission()
                    : OwnerControlledWrite.prepare(asyncPrepareContext, row.entity());
            if (admission == null) {
                component.retainUnadmitted(row);
            } else {
                DeferredRow bound = row.admission() == admission ? row
                    : new DeferredRow(row.phase(), row.level(), row.mob(), row.entity(),
                        row.hostStep(), row.rest(), admission);
                controlled.add(bound);
                int seat = admission.entry().seat().position();
                if (seat < asyncPrevSeat) {
                    asyncAlreadySorted = false;
                }
                if (seat > asyncMaxSeat) {
                    asyncMaxSeat = seat;
                }
                asyncPrevSeat = seat;
            }
        }
        if (!asyncAlreadySorted) {
            int n = controlled.size();
            boolean placed = false;
            if (asyncMaxSeat >= 0 && asyncMaxSeat < n * 2) {
                DeferredRow[] bySeat = new DeferredRow[asyncMaxSeat + 1];
                boolean collision = false;
                for (int i = 0; i < n; i++) {
                    DeferredRow r = controlled.get(i);
                    int s = r.admission().entry().seat().position();
                    if (s < 0 || bySeat[s] != null) {
                        collision = true;
                        break;
                    }
                    bySeat[s] = r;
                }
                if (!collision) {
                    controlled.clear();
                    for (int s = 0; s <= asyncMaxSeat; s++) {
                        if (bySeat[s] != null) {
                            controlled.add(bySeat[s]);
                        }
                    }
                    placed = true;
                }
            }
            if (!placed) {
                controlled.sort(java.util.Comparator.comparingInt(
                    row -> row.admission().entry().seat().position()));
            }
        }
        // Every Pre of this tick has now run (the host loop is over). Start the real reads only now,
        // against the stable post-Pre state, and drive the async graph without waiting.
        var frozenPlan = io.izzel.arclight.common.prts.kernel.KernelModule.instance()
            .plans().planOf(component.planSequence);
        NativeEntityPump.StartStatus start = NativeEntityPump.beginReads(component,
            SharedRuntime.shared(), frozenPlan, controlled, admissions);
        if (start == NativeEntityPump.StartStatus.NOT_STARTED) {
            // These rows were already host-skipped, so their real due body never ran: their business
            // is still owed even though no effect exists. Close each declared seat no-effect (no
            // ticket began) AND retain the row as real debt on the fault-retained component, so the
            // original identity stays host-skipped until explicitly resolved. Do not call this
            // "nothing owed".
            for (DeferredRow row : controlled) {
                component.retainUnadmitted(row);
                disposeSeat(row.level(), row.entity(), "component-start-failed");
            }
            NativeEntityPump.retainFaulted(component);
            return;
        }
        if (start == NativeEntityPump.StartStatus.PARTIAL_START_FAILURE) {
            // The executor may already hold nodes. beginReads retained the owed rows, registered the
            // component and armed its physical-exit fault settle; its barrier/consume refuse under
            // fault, so no world effect runs. Nothing more to drive here.
            return;
        }
        // The component's own deadline is the phase's start + 50ms; the tail never resets it.
        NativeEntityPump.ComponentStatus status =
            NativeEntityPump.finishComponent(component, controlled, admissions);
        if (status == NativeEntityPump.ComponentStatus.PENDING && component.overdue) {
            // A row whose ticket never began holds no effect; its declared seat must close no-effect
            // so the next tick's prefix log is not blocked by this tick's overdue window.
            for (DeferredRow row : component.unstarted()) {
                disposeSeat(row.level(), row.entity(), "overdue");
            }
        }
    }

    /** The identity one owner body binds for its program segments. */
    static EntityUpdateProgramContext.Identity programIdentity(LevelPhase phase,
                                                               net.minecraft.world.entity.Entity entity) {
        RowIdentity row = phase.identities.get(entity.getId());
        String worldId = row == null
            ? dimensionKey(entity.level()) : row.worldId();
        long generation = row == null ? 0L : row.generation();
        return new EntityUpdateProgramContext.Identity(worldId, entity.getId(), phase.tick,
            generation);
    }

    /** Records that a pending row reached the normal Pre observer. */
    public static void notePreSeen(net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = phaseOf(entity);
        if (phase != null && phase.rows.get(entity.getId()) == entity) {
            if (phase.preSeenRows.add(entity.getId())) {
                phase.preSeen++;
            }
        }
    }

    /** The frozen row identity captured at the pre-tick freeze, or null when this entity is not
     * a frozen row of the open phase. */
    static RowIdentity frozenIdentity(net.minecraft.world.entity.Entity entity) {
        if (entity == null) {
            return null;
        }
        LevelPhase phase = PENDING.get(dimensionKey(entity.level()));
        return phase == null ? null : phase.identities.get(entity.getId());
    }

    /** The identity one update line carries: world, entity uuid, object generation, update tick. */
    private static String identityOf(LevelPhase phase, net.minecraft.world.entity.Entity entity) {
        if (phase == null || entity == null) {
            return "";
        }
        RowIdentity row = phase.identities.get(entity.getId());
        if (row == null) {
            return dimensionKey(entity.level()) + "|" + entity.getUUID() + "|0|" + phase.tick;
        }
        return row.worldId() + "|" + entity.getUUID() + "|" + row.generation() + "|" + row.updateTick();
    }

    static void traceTicket(DeferredRow row, CommitTicket ticket) {
        if (UpdateIdentityTrace.on()) {
            UpdateIdentityTrace.line("ticket", identityOf(row.phase(), row.entity()),
                "ticket=" + ticket.ticketId(), "plan=" + ticket.planSequence(),
                "seat=" + ticket.position(), "effectRef=" + ticket.effectRef());
        }
    }

    private static void traceHostSkip(LevelPhase phase, net.minecraft.world.entity.Entity entity) {
        if (!UpdateIdentityTrace.on() || phase == null || entity == null) {
            return;
        }
        UpdateIdentityTrace.line("host-skip", identityOf(phase, entity), "hostExecuted=0", "hostSkip=1");
    }

    /** Records the real host entry of a tracked row: 1 when the host ran its own tick, 0 when the
     * pending owner body took the call instead. The pending map is consulted after the active phase,
     * because the host loop can reach a deferred row after that phase stopped reading as active. */
    public static void traceHostEntry(net.minecraft.world.entity.Entity entity, boolean hostRan) {
        if (!UpdateIdentityTrace.on() || entity == null) {
            return;
        }
        LevelPhase phase = phaseOf(entity);
        if (phase == null) {
            phase = PENDING.get(dimensionKey(entity.level()));
        }
        if (phase == null || phase.rows.get(entity.getId()) != entity) {
            if (!hostRan) {
                UpdateIdentityTrace.line("host-entry", "", "hostExecuted=0",
                    "entity=" + entity.getUUID(), "tick=" + entity.tickCount);
            }
            return;
        }
        UpdateIdentityTrace.line("host-entry", identityOf(phase, entity),
            "hostExecuted=" + (hostRan ? 1 : 0));
    }

    /** Observes the final Pre verdict at the wrapper's real consumption point. */
    public static void observePreVerdict(net.minecraft.world.entity.Entity entity, boolean canceled) {
        if (!phaseActive || entity == null) {
            return;
        }
        LevelPhase phase = phaseOf(entity);
        if (phase == null || phase.rows.get(entity.getId()) != entity) {
            return;
        }
        notePreSeen(entity);
        if (UpdateIdentityTrace.on()) {
            UpdateIdentityTrace.line("pre", identityOf(phase, entity),
                "pre=" + (canceled ? "cancel" : "pass"), "tick=" + phase.tick);
        }
        if (canceled) {
            notePreCanceled(entity);
        }
    }

    /** Records a later-priority cancellation of a pending row; no body runs. */
    public static void notePreCanceled(net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = phaseOf(entity);
        if (phase != null && phase.rows.get(entity.getId()) == entity) {
            phase.preCanceledRows.add(entity.getId());
        }
    }

    /** Records an activation-range inactive skip of a pending row. */
    public static void noteInactive(net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = phaseOf(entity);
        if (phase != null && phase.rows.get(entity.getId()) != null
            && sameLogicalRow(phase, phase.rows.get(entity.getId()), entity)) {
            phase.inactiveRows.add(entity.getId());
        }
    }

    /** Records that a body at the call site successfully entered the host Post boundary. */
    public static void noteExpectedPost(net.minecraft.world.entity.Entity entity) {
        noteExpectedPost(phaseOf(entity), entity);
    }

    private static void noteExpectedPost(LevelPhase phase, net.minecraft.world.entity.Entity entity) {
        if (phase != null && phase.expectedPostRows.add(entity.getId())) {
            phase.expectedPost++;
        }
    }

    /** Records an actual Post for a body that reached the call site; duplicate is diagnostic. */
    public static void notePost(net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = phaseOf(entity);
        if (phase == null || !phase.expectedPostRows.contains(entity.getId())) {
            return;
        }
        if (!phase.postSeenRows.add(entity.getId())) {
            phase.postDuplicate++;
            if (UpdateIdentityTrace.on()) {
                UpdateIdentityTrace.line("post", identityOf(phase, entity), "post=duplicate");
            }
        } else {
            phase.postSeen++;
            if (UpdateIdentityTrace.on()) {
                UpdateIdentityTrace.line("post", identityOf(phase, entity), "post=seen");
            }
        }
    }

    /** The last level and its dimension key: the phase lookups and the logical-row checks of one
     * row all name the same level, and the key is only the level's dimension. The pair is immutable
     * and replaced whole, so a reader never sees a level paired with another level's key. */
    private static volatile LevelDimension lastLevelDimension;

    private record LevelDimension(net.minecraft.world.level.Level level, String key) {
    }

    private static String dimensionKey(net.minecraft.world.level.Level level) {
        LevelDimension last = lastLevelDimension;
        if (last != null && last.level() == level) {
            return last.key();
        }
        String key = level.dimension().location().toString();
        lastLevelDimension = new LevelDimension(level, key);
        return key;
    }

    private static LevelPhase phaseOf(net.minecraft.world.entity.Entity entity) {
        if (!phaseActive || entity == null) {
            return null;
        }
        ServerLevel single = activeSingleLevel;
        if (single != null && entity.level() == single) {
            return activeSinglePhase;
        }
        return PENDING.get(dimensionKey(entity.level()));
    }

    /** Whether the passed entity is the same logical update this phase selected: world incarnation,
     * UUID, object generation and the tick count read when the due window froze. A reused short id
     * never inherits the row. */
    static boolean sameLogicalRow(LevelPhase phase, net.minecraft.world.entity.Entity selected,
                                  net.minecraft.world.entity.Entity entity) {
        if (phase == null || selected == null || entity == null
            || !OwnerTypeAdmission.admits(entity)) {
            return false;
        }
        RowIdentity identity = phase.identities.get(entity.getId());
        if (identity == null) {
            return false;
        }
        String worldId = dimensionKey(phase.level);
        if (!identity.worldId().equals(worldId)
            || (entity.level() != phase.level
                && !identity.worldId().equals(dimensionKey(entity.level())))) {
            return false;
        }
        io.izzel.arclight.common.prts.kernel.KernelModule module =
            io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (module.guard().worldEpochs().epochOf(worldId) != identity.worldEpoch()) {
            return false;
        }
        if (entity.getUUID().getMostSignificantBits() != identity.uuidHigh()
            || entity.getUUID().getLeastSignificantBits() != identity.uuidLow()) {
            return false;
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations.Entry genEntry =
            identity.genEntry();
        if (genEntry == null) {
            genEntry = io.izzel.arclight.common.prts.kernel.domain.entity
                .EntityObjectGenerations.shared().entryForEntity(worldId, entity.getId(),
                    entity.getUUID());
        }
        long generation = genEntry == null ? 0L : genEntry.generation();
        if (generation != identity.generation()) {
            return false;
        }
        // The body call site increments the entity tick count before Entity#tick, so the same
        // logical row is seen either before that increment or once after it.
        return entity.tickCount == identity.updateTick()
            || entity.tickCount == identity.updateTick() + 1;
    }

    static boolean sameLogicalRow(ServerLevel level, net.minecraft.world.entity.Entity selected,
                                  net.minecraft.world.entity.Entity entity) {
        LevelPhase phase = level == null ? null
            : PENDING.get(dimensionKey(level));
        return sameLogicalRow(phase, selected, entity);
    }

    /** Records the host's own terminal for one pending row that will not run its owner body: the
     * entity was removed or discarded by the level pass. The frozen seat is disposed without an
     * effect only when the same logical update is proven; every other case keeps the seat open. */
    public static void noteNativeSkip(ServerLevel level,
                                      net.minecraft.world.entity.Entity entity, String cause) {
        if (!EntityRowOwnershipWindow.enabled() || level == null || entity == null) {
            return;
        }
        LevelPhase phase = PENDING.get(dimensionKey(level));
        if (phase == null) {
            if (trace()) {
                System.out.println("[PRTS] native-skip no-phase entity=" + entity.getId()
                    + " cause=" + cause);
            }
            return;
        }
        net.minecraft.world.entity.Entity selected = phase.rows.get(entity.getId());
        if (!sameSeatOwner(phase, dimensionKey(level), selected, entity)) {
            if (trace()) {
                System.out.println("[PRTS] native-skip no-row entity=" + entity.getId()
                    + " selected=" + (selected != null) + " cause=" + cause);
            }
            return;
        }
        phase.nativeSkips.put(entity.getId(), cause);
        boolean disposed = disposeSeat(level, entity, "native-" + cause);
        if (trace()) {
            System.out.println("[PRTS] native-skip entity=" + entity.getId() + " cause=" + cause
                + " disposed=" + disposed);
        }
    }

    /** Closes the declared seat of a compat row before the host runs its original tick: the compat
     * row was declared in the frozen plan but has no ticket, so its seat would otherwise block every
     * later seat. Only a row that was actually declared is disposed. */
    private static void closeCompatSeat(net.minecraft.world.entity.Entity entity, String cause,
                                        boolean declared) {
        if (!declared || !(entity.level() instanceof ServerLevel level)) {
            return;
        }
        noteNativeSkip(level, entity, "compat-" + cause);
    }

    /** Whether this entity owns the frozen seat recorded under its id in {@code phase}, including
     * non-Mob admitted entities and entities that changed dimension or admission state mid-tick. */
    private static boolean sameSeatOwner(LevelPhase phase, String worldId,
                                         net.minecraft.world.entity.Entity selected,
                                         net.minecraft.world.entity.Entity entity) {
        if (phase == null || entity == null || worldId == null) {
            return false;
        }
        RowIdentity identity = phase.identities.get(entity.getId());
        if (identity == null || !identity.worldId().equals(worldId)) {
            return false;
        }
        io.izzel.arclight.common.prts.kernel.KernelModule module =
            io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        if (module.guard().worldEpochs().epochOf(worldId) != identity.worldEpoch()) {
            return false;
        }
        if (entity.getUUID().getMostSignificantBits() != identity.uuidHigh()
            || entity.getUUID().getLeastSignificantBits() != identity.uuidLow()) {
            return false;
        }
        if (selected != null && selected != entity) {
            return false;
        }
        if (entity.level() == phase.level) {
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations.Entry genEntry =
                identity.genEntry();
            if (genEntry == null) {
                genEntry = io.izzel.arclight.common.prts.kernel.domain.entity
                    .EntityObjectGenerations.shared().entryForEntity(worldId, entity.getId(),
                        entity.getUUID());
            }
            long generation = genEntry == null ? 0L : genEntry.generation();
            if (generation != identity.generation()) {
                return false;
            }
        } else if (selected != entity) {
            return false;
        }
        return entity.tickCount == identity.updateTick()
            || entity.tickCount == identity.updateTick() + 1;
    }

    /** Disposes the frozen seat of one row that ended before its owner body: the plan's place must
     * not stay open, or every later seat waits on it. */
    private static boolean disposeSeat(ServerLevel level, net.minecraft.world.entity.Entity entity,
                                       String cause) {
        if (level == null || entity == null) {
            return false;
        }
        io.izzel.arclight.common.prts.kernel.KernelModule module =
            io.izzel.arclight.common.prts.kernel.KernelModule.instance();
        io.izzel.arclight.common.prts.kernel.commit.CommitController controller =
            module.commitController();
        if (controller == null || !controller.executable()) {
            if (trace()) {
                System.out.println("[PRTS] dispose-seat no-controller cause=" + cause);
            }
            return false;
        }
        String worldId = dimensionKey(level);
        LevelPhase phase = PENDING.get(worldId);
        if (!sameSeatOwner(phase, worldId, null, entity)) {
            return false;
        }
        var plan = phase.frozenPlan;
        var declarations = phase.frozenDeclarations;
        if (plan == null || declarations == null || declarations.planSequence() != plan.planSequence()) {
            return false;
        }
        RowIdentity identity = phase.identities.get(entity.getId());
        String nodeKey = io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations.ENTITY_STATE_PREFIX + identity.uuidHigh() + ":"
            + identity.uuidLow() + ":" + identity.generation();
        var plans = module.plans();
        var exact = plans.resolveIn(plan.planSequence(), plans.lifecycle(), worldId, "entity", nodeKey);
        int position = exact == null ? -1 : exact.position();
        if (position < 0) {
            if (trace()) {
                System.out.println("[PRTS] dispose-seat no-position entity=" + entity.getId()
                    + " plan=" + plan.planSequence() + " node=" + nodeKey + " cause=" + cause);
            }
            return false;
        }
        io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations.Entry entry =
            declarations.entryAt(new io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations
                .Seat(worldId, "entity", plan.planSequence(), position));
        if (entry == null || !entry.nodeKey().equals(nodeKey)
            || entry.worldEpoch() != identity.worldEpoch()
            || entry.kind() != io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations
                .TargetKind.ENTITY) {
            if (trace()) {
                System.out.println("[PRTS] dispose-seat no-entry entity=" + entity.getId()
                    + " plan=" + plan.planSequence() + " position=" + position + " cause=" + cause);
            }
            return false;
        }
        var result = controller.disposeNoEffect(declarations, entry, cause);
        if (trace()) {
            System.out.println("[PRTS] dispose-seat plan=" + plan.planSequence() + " position="
                + position + " cause=" + cause + " disposed=" + result.disposed()
                + " duplicate=" + result.duplicate() + " diag=" + result.diagnostic());
        }
        return result.disposed();
    }

    /** Closes the seat of a declared row the host ended without an owner body, using only the
     * native state of this same level pass; a still-live row stays open. */
    private static void disposeNativeCancelledRows(java.util.List<DeferredRow> controlled) {
        int totalRows = 0;
        boolean anyNativeSkips = false;
        for (LevelPhase phase : PENDING.values()) {
            if (phase.level != null) {
                totalRows += phase.rows.size();
                if (!phase.nativeSkips.isEmpty()) {
                    anyNativeSkips = true;
                }
            }
        }
        if (totalRows == 0 && !anyNativeSkips) {
            return;
        }
        if (!anyNativeSkips && totalRows == controlled.size()) {
            boolean allInPending = true;
            for (int i = 0, n = controlled.size(); i < n; i++) {
                DeferredRow row = controlled.get(i);
                if (row.phase() == null || row.phase().rows.get(row.entity().getId()) == null) {
                    allInPending = false;
                    break;
                }
            }
            if (allInPending) {
                return;
            }
        }
        it.unimi.dsi.fastutil.ints.IntOpenHashSet started =
            new it.unimi.dsi.fastutil.ints.IntOpenHashSet(Math.max(16, controlled.size() * 2));
        for (int i = 0; i < controlled.size(); i++) {
            started.add(controlled.get(i).entity().getId());
        }
        for (java.util.Map.Entry<String, LevelPhase> levelEntry : PENDING.entrySet()) {
            LevelPhase phase = levelEntry.getValue();
            ServerLevel level = phase.level;
            if (level == null) {
                continue;
            }
            phase.rows.forEach((entityId, entity) -> {
                if (started.contains(entityId) || entity == null) {
                    return;
                }
                String cause;
                if (phase.nativeSkips.containsKey(entityId)) {
                    cause = phase.nativeSkips.get(entityId);
                } else if (phase.inactiveRows.contains(entityId)) {
                    // The activation branch at the original tick entry ended this pass before the
                    // body: only the controlled full body is known to be skipped, not the whole
                    // update or its other native obligations.
                    cause = "inactive-tick";
                } else if (phase.preCanceledRows.contains(entityId)) {
                    cause = "pre-cancelled";
                } else if (entity.isRemoved() || !entity.isAlive()) {
                    cause = "removed";
                } else if (entity.isPassenger()) {
                    cause = "passenger";
                } else if (entity.level() != level) {
                    cause = "level-changed";
                } else if (level.tickRateManager().isEntityFrozen(entity)) {
                    cause = "frozen";
                } else if (!level.isPositionEntityTicking(entity.blockPosition())) {
                    cause = "out-of-range";
                } else {
                    // The host EntityTickList pass already finished without deferring this row;
                    // close its declared seat no-effect so later seats never stall behind it.
                    cause = "host-skipped";
                }
                noteNativeSkip(level, entity, cause);
            });
        }
    }

    /** The per-tick accounting identity the trace asserts: every selected row ends as executed,
     * fallback, terminal or compat, and every due row additionally accounts for the left buckets.
     * Host skips count executed and terminal rows only because a compat row was ticked by the host
     * at its original call site, not skipped by it. */
    static boolean equations(int selected, int executed, int fallback, int terminal, int compat,
                             int left, int due, int leftPreCanceled, int leftBodySkipped,
                             long delta) {
        return selected == executed + fallback + terminal + compat + left
            && due == executed + fallback + terminal + compat + leftPreCanceled + leftBodySkipped
            && delta == executed + terminal;
    }

    /** Reconciles and reports one level's owner phase after the host entity pass. */
    public static void endTick(ServerLevel level) {
        if (level == null) {
            return;
        }
        String dimKey = dimensionKey(level);
        LevelPhase phase = PENDING.remove(dimKey);
        if (PENDING.isEmpty()) {
            activeSingleLevel = null;
            activeSinglePhase = null;
            phaseActive = false;
        } else if (PENDING.size() == 1) {
            LevelPhase remaining = PENDING.values().iterator().next();
            activeSingleLevel = remaining.level;
            activeSinglePhase = remaining;
            phaseActive = true;
        } else {
            activeSingleLevel = null;
            activeSinglePhase = null;
            phaseActive = true;
        }
        if (phase == null) {
            return;
        }
        long hostSkips = RestOwnerWiring.skips();
        long delta = hostSkips - phase.skipsAtStart;
        int[] leftBuckets = new int[5];
        phase.rows.forEach((id, villager) -> {
            // Actual reached boundaries take precedence over removal/activation guesses.
            if (phase.preCanceledRows.contains(id)) {
                leftBuckets[2]++;
            } else if (phase.preSeenRows.contains(id)) {
                leftBuckets[4]++;
            } else if ("removed".equals(phase.nativeSkips.get(id))
                || villager == null || villager.isRemoved() || !villager.isAlive()) {
                leftBuckets[0]++;
            } else if (phase.nativeSkips.containsKey(id)
                || phase.inactiveRows.contains(id)) {
                leftBuckets[1]++;
            } else {
                leftBuckets[3]++;
            }
        });
        int leftGone = leftBuckets[0];
        int leftInactive = leftBuckets[1];
        int leftPreCanceled = leftBuckets[2];
        int leftNoPre = leftBuckets[3];
        int leftBodySkipped = leftBuckets[4];
        int left = leftGone + leftInactive + leftPreCanceled + leftNoPre + leftBodySkipped;
        totalSelected += phase.selected;
        totalExecuted += phase.executed;
        totalFallback += phase.fallback;
        totalCompat += phase.compat;
        totalLeft += left;
        String line = "tick=" + phase.tick + " selected=" + phase.selected + " executed="
            + phase.executed + " fallback=" + phase.fallback + " terminal=" + phase.terminal
            + " compat=" + phase.compat
            + " leftPending=" + left + " due=" + phase.preSeen + " leftGone=" + leftGone
            + " leftInactive=" + leftInactive + " leftPreCanceled=" + leftPreCanceled
            + " leftNoPre=" + leftNoPre + " leftBodySkipped=" + leftBodySkipped
            + " expectedPost=" + phase.expectedPost + " postSeen=" + phase.postSeen
            + " postDuplicate=" + phase.postDuplicate
            + " hostSkipsDelta=" + delta + " hostSkipsTotal=" + hostSkips;
        if (!trace()) {
            if (phase.component == null && !NativeEntityPump.hasPendingComponents()
                && !NativeEntityPump.hasRetainedObligations()) {
                phase.reset();
                REUSABLE_PHASES.put(dimKey, phase);
            }
            return;
        }
        boolean equation = equations(phase.selected, phase.executed, phase.fallback,
            phase.terminal, phase.compat, left, phase.preSeen, leftPreCanceled, leftBodySkipped,
            delta);
        System.out.println("[PRTS] phaseEnd " + line);
        if (phase.postSeen != phase.expectedPost) {
            System.out.println("[PRTS] boundary mismatch expectedPost=" + phase.expectedPost
                + " postSeen=" + phase.postSeen + " tick=" + phase.tick);
        }
        if (leftBodySkipped > 0) {
            System.out.println("[PRTS] leftBodySkipped=" + leftBodySkipped + " tick=" + phase.tick);
        }
        if (leftNoPre > 0) {
            System.out.println("[PRTS] leftNoPre=" + leftNoPre + " tick=" + phase.tick);
        }
        if (!equation) {
            System.out.println("[PRTS] phaseEquation ok=false selected=" + phase.selected
                + " executed=" + phase.executed + " fallback=" + phase.fallback
                + " terminal=" + phase.terminal + " compat=" + phase.compat
                + " left=" + left + " due=" + phase.preSeen
                + " preCanceled=" + leftPreCanceled + " bodySkipped=" + leftBodySkipped
                + " hostSkipsDelta=" + delta);
        }
        if (phase.walkSelected > 0) {
            System.out.println("[PRTS] owner-walk-end dim="
                + level.dimension().location() + " selected=" + phase.walkSelected
                + " executed=" + phase.walkExecuted + " total=" + phase.selected);
        }
        try {
            Path path = Path.of("logs/owner-phase-end.tsv");
            Files.createDirectories(path.getParent());
            boolean header = !Files.exists(path);
            String row = line.replace(' ', '\t');
            String text = (header ? "tick\tselected\texecuted\tfallback\tterminal\tcompat"
                + "\tleftPending\tdue\tleftGone\tleftInactive\tleftPreCanceled\tleftNoPre"
                + "\tleftBodySkipped\texpectedPost\tpostSeen\tpostDuplicate\thostSkipsDelta"
                + "\thostSkipsTotal\n" : "") + row
                .replace("tick=", "").replace("selected=", "").replace("executed=", "")
                .replace("fallback=", "").replace("terminal=", "").replace("leftPending=", "")
                .replace("due=", "").replace("leftGone=", "").replace("leftInactive=", "")
                .replace("leftPreCanceled=", "").replace("leftNoPre=", "")
                .replace("leftBodySkipped=", "").replace("expectedPost=", "")
                .replace("postSeen=", "").replace("postDuplicate=", "")
                .replace("hostSkipsDelta=", "").replace("hostSkipsTotal=", "") + "\n";
            Files.writeString(path, text, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // A diagnostic write failure must not change the tick.
        }
    }

    /** Pure selector after admission; kept separate so tests can construct due rows. */
    static List<EntityDueWindow.Row> selectRows(EntityDueCapture.Window window, String levelId) {
        List<EntityDueWindow.Row> rows = new ArrayList<>();
        if (window == null || levelId == null) {
            return rows;
        }
        for (EntityDueWindow.World world : window.worlds()) {
            if (!levelId.equals(world.worldId())) {
                continue;
            }
            for (EntityDueWindow.Row row : world.rows()) {
                if (OwnerZoneAdmission.admits(row) && row.classTag() != null
                    && row.classTag().endsWith("Villager")) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    /** The host/body guard shared by the walking slice and the wider due-row selection. The pure
     * form is package-visible so the selection rules stay testable without a live level. */
    private static net.minecraft.world.entity.Entity admitWalkCandidate(
            net.minecraft.world.entity.Entity entity) {
        if (!OwnerTypeAdmission.admits(entity)) {
            return null;
        }
        if (entity instanceof Villager villager) {
            return admitsFullBody(villager) ? villager : null;
        }
        if (entity instanceof Mob mob) {
            return admitsPassive(mob) ? mob : null;
        }
        return admitsNonMob(entity) ? entity : null;
    }

    private static boolean admitsPassive(Mob mob) {
        if (mob instanceof net.minecraft.world.entity.monster.Creeper creeper
            && creeper.getSwellDir() > 0) {
            return false;
        }
        if (EntityAdmissionPolicy.tier2Enabled()) {
            return mob.isAlive() && !mob.isRemoved() && !mob.isNoAi() && !mob.isPassenger()
                && !hasCompatPassenger(mob);
        }
        return mob.isAlive() && !mob.isRemoved() && !mob.isNoAi() && !mob.isPassenger()
            && !hasCompatPassenger(mob)
            && mob.getPose() != Pose.SLEEPING
            && (mob.getBrain() == null || !mob.getBrain().isActive(Activity.REST));
    }

    private static boolean admitsNonMob(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof net.minecraft.world.entity.item.PrimedTnt tnt && tnt.getFuse() <= 1) {
            return false;
        }
        return !entity.isRemoved() && !entity.isPassenger() && !hasCompatPassenger(entity);
    }

    static boolean hasCompatPassenger(net.minecraft.world.entity.Entity root) {
        if (root == null || !root.isVehicle()) {
            return false;
        }
        for (net.minecraft.world.entity.Entity passenger : root.getPassengers()) {
            EntityAdmissionPolicy.Tier tier = EntityAdmissionPolicy.classify(passenger);
            if (tier.isCompat() || !EntityAdmissionPolicy.tierAdmitted(tier)
                || hasCompatPassenger(passenger)) {
                return true;
            }
        }
        return false;
    }

    static boolean admitsFullBody(boolean alive, boolean removed, boolean noAi, boolean passenger,
                                  boolean hostWouldRun, boolean sleeping, boolean rest,
                                  boolean panic, boolean hurt) {
        return alive && !removed && !noAi && !passenger && hostWouldRun
            && !sleeping && !rest && !panic && !hurt;
    }

    private static boolean admitsFullBody(Villager villager) {
        return admitsFullBody(villager.isAlive(), villager.isRemoved(), villager.isNoAi(),
            villager.isPassenger(), hostWouldRunFullBody(villager),
            villager.getPose() == Pose.SLEEPING,
            villager.getBrain().isActive(Activity.REST),
            villager.getBrain().isActive(Activity.PANIC),
            villager.hurtTime != 0);
    }

    /** Whether the host tick loop would run the full body of this entity in this pass: a row the
     * host would only inactive-tick must not be taken by the owner, or the two paths diverge. */
    private static boolean hostWouldRunFullBody(net.minecraft.world.entity.Entity entity) {
        if (!io.izzel.arclight.i18n.ArclightConfig.spec().getOptimization()
            .useActivationAndTrackingRange()) {
            return true;
        }
        return org.spigotmc.ActivationRange.checkIfActive(entity);
    }

    private static EntityDueWindow.World findTargetWorld(EntityDueCapture.Window window,
                                                         String levelId) {
        for (EntityDueWindow.World world : window.worlds()) {
            if (levelId.equals(world.worldId())) {
                return world;
            }
        }
        return null;
    }

    private static final int PARALLEL_SELECT_MIN = 256;
    private static final io.izzel.arclight.common.prts.kernel.generic.GenericCancel SELECT_CANCEL =
        new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
            @Override public boolean cancelled() { return false; }
            @Override public boolean cancel() { return false; }
            @Override public void markEffectPossible() { }
            @Override public boolean effectPossible() { return false; }
        };

    private static List<net.minecraft.world.entity.Entity> select(
            ServerLevel level, EntityDueWindow.World targetWorld,
            String levelId, long worldEpoch, LevelPhase phase,
            java.util.List<net.minecraft.world.entity.Entity> dueEntities) {
        if (targetWorld == null || targetWorld.rows().isEmpty()) {
            return new ArrayList<>(0);
        }
        List<EntityDueWindow.Row> worldRows = targetWorld.rows();
        int rowCount = worldRows.size();
        int rowCap = OwnerScale.rowCap(MAX_ROWS, rowCount);
        boolean walkEnabled = OwnerZoneAdmission.walkSlice();
        boolean activationCheck = io.izzel.arclight.i18n.ArclightConfig.spec().getOptimization()
            .useActivationAndTrackingRange();
        phase.activationCheck = activationCheck;
        boolean tier1 = EntityAdmissionPolicy.tier1Enabled();
        boolean tier2 = EntityAdmissionPolicy.tier2Enabled();
        boolean tier3 = EntityAdmissionPolicy.tier3Enabled();
        io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations generations =
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations.shared();
        WorkerPool pool = SharedRuntime.shared().pool();
        boolean parallel = rowCount >= PARALLEL_SELECT_MIN && pool != null && pool.accepting()
            && pool.count() > 1;
        net.minecraft.world.entity.Entity[] matchedEntity =
            new net.minecraft.world.entity.Entity[rowCount];
        byte[] matchedKind = new byte[rowCount];
        boolean[] matchedControlled = new boolean[rowCount];
        long[] matchedHostStep = new long[rowCount];
        RowIdentity[] matchedIdentity = new RowIdentity[rowCount];
        boolean ownerEnabled = EntityRowOwnershipWindow.enabled();
        boolean segmentsAdmitted = EntityUpdateSegmentPolicy.admitsWorker(DECLARED_SEGMENTS);
        boolean reuseLiveDue = dueEntities != null && !dueEntities.isEmpty();
        java.util.concurrent.atomic.AtomicBoolean anyRest = new java.util.concurrent.atomic.AtomicBoolean(false);
        if (parallel) {
            if (ownerEnabled) {
                if (reuseLiveDue) {
                    boolean aligned = dueEntities.size() == rowCount
                        && dueEntities.get(0) != null
                        && dueEntities.get(0).getId() == worldRows.get(0).entityId()
                        && dueEntities.get(rowCount - 1) != null
                        && dueEntities.get(rowCount - 1).getId() == worldRows.get(rowCount - 1).entityId();
                    EntityIdTables.FastEntityIdMap<net.minecraft.world.entity.Entity> dueById = null;
                    if (!aligned) {
                        dueById = new EntityIdTables.FastEntityIdMap<>(dueEntities.size());
                        for (int i = 0, n = dueEntities.size(); i < n; i++) {
                            net.minecraft.world.entity.Entity e = dueEntities.get(i);
                            if (e != null) {
                                dueById.put(e.getId(), e);
                            }
                        }
                    }
                    final EntityIdTables.FastEntityIdMap<net.minecraft.world.entity.Entity> lookup = dueById;
                    java.util.concurrent.atomic.AtomicBoolean anyMismatch =
                        new java.util.concurrent.atomic.AtomicBoolean(false);
                    pool.parallelFor(rowCount, 256, (start, end) ->
                        classifyLiveDueRange(dueEntities, lookup, worldRows, levelId, worldEpoch,
                            walkEnabled, activationCheck, tier1, tier2, tier3, segmentsAdmitted,
                            generations, matchedEntity, matchedKind, matchedControlled,
                            matchedHostStep, matchedIdentity, anyRest, anyMismatch, start, end));
                    if (anyMismatch.get()) {
                        for (int i = 0; i < rowCount; i++) {
                            if (matchedKind[i] != 0) {
                                continue;
                            }
                            EntityDueWindow.Row row = worldRows.get(i);
                            if (!OwnerZoneAdmission.admitsEntityRow(row, tier3)) {
                                continue;
                            }
                            net.minecraft.world.entity.Entity candidate = lookup != null
                                ? lookup.get(row.entityId())
                                : (i < dueEntities.size() ? dueEntities.get(i) : null);
                            if (candidate != null && candidate.getId() == row.entityId()
                                && candidate.tickCount == row.tickCount()) {
                                continue;
                            }
                            classifySelectRange(level, worldRows, levelId, worldEpoch, walkEnabled,
                                tier1, tier2, tier3, true, segmentsAdmitted, generations,
                                matchedEntity, matchedKind, matchedControlled, matchedHostStep,
                                matchedIdentity, anyRest, i, i + 1);
                            if (matchedKind[i] != 0 && activationCheck
                                && !org.spigotmc.ActivationRange.checkIfActive(matchedEntity[i])) {
                                matchedKind[i] = 0;
                                matchedEntity[i] = null;
                            }
                        }
                    }
                } else {
                    net.minecraft.world.entity.Entity[] resolved =
                        new net.minecraft.world.entity.Entity[rowCount];
                    for (int i = 0; i < rowCount; i++) {
                        EntityDueWindow.Row row = worldRows.get(i);
                        if (!OwnerZoneAdmission.admitsEntityRow(row, tier3)) {
                            continue;
                        }
                        resolved[i] = resolveDueEntity(level, row);
                    }
                    pool.parallelFor(rowCount, 256, (start, end) ->
                        classifyResolvedRange(resolved, worldRows, levelId, worldEpoch, walkEnabled,
                            tier1, tier2, tier3, segmentsAdmitted, generations, matchedEntity,
                            matchedKind, matchedControlled, matchedHostStep, matchedIdentity,
                            anyRest, start, end));
                }
            }
        } else {
            classifySelectRange(level, worldRows, levelId, worldEpoch, walkEnabled,
                tier1, tier2, tier3, ownerEnabled, segmentsAdmitted, generations, matchedEntity,
                matchedKind, matchedControlled, matchedHostStep, matchedIdentity, anyRest, 0, rowCount);
        }
        List<net.minecraft.world.entity.Entity> selected =
            new ArrayList<>(Math.min(rowCap, rowCount));
        boolean scaleOn = OwnerScale.enabled();
        int firstPass = anyRest.get() ? 1 : 2;
        boolean activeCheckedInWorker = parallel && ownerEnabled && reuseLiveDue;
        for (int pass = firstPass; pass <= 2; pass++) {
            Slice targetSlice = pass == 1 ? Slice.REST : Slice.WALK;
            for (int i = 0; i < rowCount; i++) {
                if (matchedKind[i] != pass) {
                    continue;
                }
                net.minecraft.world.entity.Entity entity = matchedEntity[i];
                if (activationCheck && !activeCheckedInWorker
                    && !org.spigotmc.ActivationRange.checkIfActive(entity)) {
                    continue;
                }
                if (selected.size() < rowCap) {
                    int id = entity.getId();
                    selected.add(entity);
                    phase.rows.put(id, entity);
                    phase.hostSteps.put(id, matchedHostStep[i]);
                    phase.slice.put(id, targetSlice);
                    phase.preAdmittedChecked.add(id);
                    if (matchedControlled[i]) {
                        phase.preAdmittedControlled.add(id);
                    }
                    phase.identities.put(id, matchedIdentity[i]);
                    if (pass == 2) {
                        phase.walkSelected++;
                    }
                } else {
                    phase.truncated++;
                    if (scaleOn) {
                        OwnerScale.noteTruncated();
                    }
                }
            }
        }
        if (phase.truncated > 0) {
            System.out.println("[PRTS] owner-phase truncated=" + phase.truncated);
        }
        return selected;
    }

    private static byte classifyEntityKind(net.minecraft.world.entity.Entity entity,
                                           boolean walkEnabled, boolean tier1, boolean tier2,
                                           boolean tier3) {
        if (entity == null || entity.isRemoved()) {
            return 0;
        }
        EntityAdmissionPolicy.Tier tier = EntityAdmissionPolicy.classify(entity);
        if (tier.isCompat()) {
            EntityAdmissionPolicy.noteCompat(tier);
            return 0;
        }
        if (entity instanceof Villager villager) {
            if (!villager.isAlive() || villager.isNoAi()) {
                return 0;
            }
            if (tier2 && walkEnabled && !villager.isPassenger() && !hasCompatPassenger(villager)) {
                return 2;
            }
            boolean sleeping = villager.getPose() == Pose.SLEEPING;
            boolean rest = villager.getBrain().isActive(Activity.REST);
            if (sleeping && rest) {
                return 1;
            }
            if (walkEnabled && !sleeping && !rest && !villager.isPassenger()
                && villager.hurtTime == 0 && !villager.getBrain().isActive(Activity.PANIC)) {
                return 2;
            }
            return 0;
        }
        if (entity instanceof Mob mob) {
            boolean admitted = (tier == EntityAdmissionPolicy.Tier.TIER1_PASSIVE_BRAIN && tier1)
                || (tier == EntityAdmissionPolicy.Tier.TIER2_COMBAT_MOB && tier2);
            if (walkEnabled && admitted && admitsPassive(mob)) {
                return 2;
            }
            return 0;
        }
        if (walkEnabled && tier == EntityAdmissionPolicy.Tier.TIER3_NON_MOB_ENTITY && tier3
            && admitsNonMob(entity)) {
            return 2;
        }
        return 0;
    }

    private static void classifyLiveDueRange(
            java.util.List<net.minecraft.world.entity.Entity> dueEntities,
            EntityIdTables.FastEntityIdMap<net.minecraft.world.entity.Entity> dueById,
            List<EntityDueWindow.Row> worldRows, String levelId, long worldEpoch,
            boolean walkEnabled, boolean activationCheck, boolean tier1, boolean tier2,
            boolean tier3, boolean segmentsAdmitted,
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations generations,
            net.minecraft.world.entity.Entity[] matchedEntity, byte[] matchedKind,
            boolean[] matchedControlled, long[] matchedHostStep, RowIdentity[] matchedIdentity,
            java.util.concurrent.atomic.AtomicBoolean anyRest,
            java.util.concurrent.atomic.AtomicBoolean anyMismatch, int start, int end) {
        boolean localRest = false;
        boolean localMismatch = false;
        int dueSize = dueEntities.size();
        for (int i = start; i < end; i++) {
            EntityDueWindow.Row row = worldRows.get(i);
            if (!OwnerZoneAdmission.admitsEntityRow(row, tier3)) {
                if (row != null && row.reason() == EntityEligibility.Reason.PLAYER) {
                    EntityAdmissionPolicy.noteCompat(EntityAdmissionPolicy.Tier.COMPAT_PLAYER);
                } else if (row != null && row.reason() == EntityEligibility.Reason.THIRD_PARTY) {
                    EntityAdmissionPolicy.noteCompat(EntityAdmissionPolicy.Tier.COMPAT_MODDED);
                }
                continue;
            }
            net.minecraft.world.entity.Entity entity = dueById != null
                ? dueById.get(row.entityId())
                : (i < dueSize ? dueEntities.get(i) : null);
            if (entity == null || entity.getId() != row.entityId()
                || entity.tickCount != row.tickCount()) {
                localMismatch = true;
                continue;
            }
            byte kind = classifyEntityKind(entity, walkEnabled, tier1, tier2, tier3);
            if (kind == 0) {
                continue;
            }
            if (activationCheck && !org.spigotmc.ActivationRange.checkIfActive(entity)) {
                continue;
            }
            if (kind == 1) {
                localRest = true;
            }
            matchedEntity[i] = entity;
            matchedKind[i] = kind;
            matchedControlled[i] = segmentsAdmitted && admitsControlledBody(entity);
            matchedHostStep[i] = row.hostStep();
            java.util.UUID uuid = entity.getUUID();
            var genEntry = generations.observeEntry(levelId, worldEpoch, entity.getId(), uuid);
            long generation = genEntry == null ? 0L : genEntry.generation();
            matchedIdentity[i] = new RowIdentity(levelId, worldEpoch,
                uuid.getMostSignificantBits(), uuid.getLeastSignificantBits(),
                generation, entity.tickCount, genEntry);
        }
        if (localRest) {
            anyRest.set(true);
        }
        if (localMismatch) {
            anyMismatch.set(true);
        }
    }

    private static void classifyResolvedRange(
            net.minecraft.world.entity.Entity[] resolved, List<EntityDueWindow.Row> worldRows,
            String levelId, long worldEpoch, boolean walkEnabled, boolean tier1,
            boolean tier2, boolean tier3, boolean segmentsAdmitted,
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations generations,
            net.minecraft.world.entity.Entity[] matchedEntity, byte[] matchedKind,
            boolean[] matchedControlled, long[] matchedHostStep, RowIdentity[] matchedIdentity,
            java.util.concurrent.atomic.AtomicBoolean anyRest, int start, int end) {
        boolean localRest = false;
        for (int i = start; i < end; i++) {
            net.minecraft.world.entity.Entity entity = resolved[i];
            byte kind = classifyEntityKind(entity, walkEnabled, tier1, tier2, tier3);
            if (kind == 0) {
                continue;
            }
            if (kind == 1) {
                localRest = true;
            }
            matchedEntity[i] = entity;
            matchedKind[i] = kind;
            matchedControlled[i] = segmentsAdmitted && admitsControlledBody(entity);
            matchedHostStep[i] = worldRows.get(i).hostStep();
            java.util.UUID uuid = entity.getUUID();
            var genEntry = generations.observeEntry(levelId, worldEpoch, entity.getId(), uuid);
            long generation = genEntry == null ? 0L : genEntry.generation();
            matchedIdentity[i] = new RowIdentity(levelId, worldEpoch,
                uuid.getMostSignificantBits(), uuid.getLeastSignificantBits(),
                generation, entity.tickCount, genEntry);
        }
        if (localRest) {
            anyRest.set(true);
        }
    }

    private static void classifySelectRange(
            ServerLevel level, List<EntityDueWindow.Row> worldRows, String levelId,
            long worldEpoch, boolean walkEnabled, boolean tier1, boolean tier2, boolean tier3,
            boolean ownerEnabled, boolean segmentsAdmitted,
            io.izzel.arclight.common.prts.kernel.domain.entity.EntityObjectGenerations generations,
            net.minecraft.world.entity.Entity[] matchedEntity, byte[] matchedKind,
            boolean[] matchedControlled, long[] matchedHostStep, RowIdentity[] matchedIdentity,
            java.util.concurrent.atomic.AtomicBoolean anyRest, int start, int end) {
        if (!ownerEnabled) {
            return;
        }
        boolean localRest = false;
        for (int i = start; i < end; i++) {
            EntityDueWindow.Row row = worldRows.get(i);
            if (!OwnerZoneAdmission.admitsEntityRow(row, tier3)) {
                continue;
            }
            net.minecraft.world.entity.Entity entity = resolveDueEntity(level, row);
            byte kind = classifyEntityKind(entity, walkEnabled, tier1, tier2, tier3);
            if (kind == 0) {
                continue;
            }
            if (kind == 1) {
                localRest = true;
            }
            matchedEntity[i] = entity;
            matchedKind[i] = kind;
            matchedControlled[i] = segmentsAdmitted && admitsControlledBody(entity);
            matchedHostStep[i] = row.hostStep();
            java.util.UUID uuid = entity.getUUID();
            var genEntry = generations.observeEntry(levelId, worldEpoch, entity.getId(), uuid);
            long generation = genEntry == null ? 0L : genEntry.generation();
            matchedIdentity[i] = new RowIdentity(levelId, worldEpoch,
                uuid.getMostSignificantBits(), uuid.getLeastSignificantBits(),
                generation, entity.tickCount, genEntry);
        }
        if (localRest) {
            anyRest.set(true);
        }
    }

    private static net.minecraft.world.entity.Entity resolveDueEntity(ServerLevel level,
                                                                      EntityDueWindow.Row row) {
        var entity = level.getEntity(row.entityId());
        if (entity == null) {
            return null;
        }
        var uuid = entity.getUUID();
        return uuid.getMostSignificantBits() == row.uuidHigh()
            && uuid.getLeastSignificantBits() == row.uuidLow() && entity.tickCount == row.tickCount()
            ? entity : null;
    }

    /** The walking slice names villagers and the exact passive types (cow, sheep). */
    private static boolean isWalkTypeTag(String tag) {
        return tag != null && (tag.endsWith("Villager") || Cow.class.getName().equals(tag)
            || Sheep.class.getName().equals(tag));
    }

    /** Pure walking-row selector; live pose/passenger checks happen in select. */
    static List<EntityDueWindow.Row> selectRowsWalk(EntityDueCapture.Window window,
                                                    String levelId) {
        List<EntityDueWindow.Row> rows = new ArrayList<>();
        if (window == null || levelId == null) {
            return rows;
        }
        for (EntityDueWindow.World world : window.worlds()) {
            if (!levelId.equals(world.worldId())) {
                continue;
            }
            for (EntityDueWindow.Row row : world.rows()) {
                if (OwnerZoneAdmission.admitsWalk(row) && isWalkTypeTag(row.classTag())) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    private static int levelIdRows(EntityDueCapture.Window window, String levelId) {
        int count = 0;
        for (EntityDueWindow.World world : window.worlds()) {
            if (levelId.equals(world.worldId())) {
                count += world.rows().size();
            }
        }
        return count;
    }

    private static Map<EntityEligibility.Reason, Integer> histogram(
        EntityDueCapture.Window window, String levelId) {
        Map<EntityEligibility.Reason, Integer> counts = new EnumMap<>(EntityEligibility.Reason.class);
        if (window == null) {
            return counts;
        }
        for (EntityDueWindow.World world : window.worlds()) {
            if (!levelId.equals(world.worldId())) {
                continue;
            }
            for (EntityDueWindow.Row row : world.rows()) {
                counts.merge(row.reason(), 1, Integer::sum);
            }
        }
        return counts;
    }

    /** One gated summary at server stop; no per-tick I/O when the diagnostic is off. */
    public static void stopSummary() {
        if (totalSelected > 0L || totalExecuted > 0L || totalLeft > 0L) {
            System.out.println("[PRTS] phaseSummary selected=" + totalSelected + " executed="
                + totalExecuted + " fallback=" + totalFallback + " compat=" + totalCompat
                + " leftPending=" + totalLeft);
        }
        if (io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeEntityPhase
            .enabled()) {
            NativeEntityPump.stopSummary();
        }
    }

    /**
     * The owner boundary the point-of-interest wiring calls to keep a record's capacity prefix on the
     * same terminal row. The coordinator binds the collector to the ticket's exact effect slot before
     * the body runs; a call with no bound body is a harmless no-op. Neither call waits on a lane or a
     * future: a reserving call only enters the store's short synchronized capacity monitor.
     */
    public static final class PoiCapacityBridge {

        private PoiCapacityBridge() {
        }

        /** Reserves the bounded suffix room one mutation needs before its effect. A host path with no
         * owner body gets {@link Reservation#NOOP}; a null answer means the owner body had no capacity
         * for the mutation, so it must not run its effect. */
        public static Reservation preReserve(String worldId, long worldIncarnation, long blockPos,
                                             long generation) {
            return EntityEffectPayload.PoiCapacityPrefixes.preReserve(worldId, worldIncarnation,
                blockPos, generation);
        }

        /** Records the capacity state one mutation really reached for its handle. False means a no-op
         * handle, a handle of another body, or an already-used handle. */
        public static boolean record(Reservation reservation, long knownRevision, int lastFreeTickets,
                                     boolean capacityKnown) {
            return EntityEffectPayload.PoiCapacityPrefixes.record(reservation, knownRevision,
                lastFreeTickets, capacityKnown);
        }

        /** The one-time handle a mutation holds from preReserve to record. It is opaque to the caller:
         * it binds the body collector, the per-execution sequence id and the exact record identity,
         * and only the collector that minted it may fill it. {@link #NOOP} is the singleton a host path
         * with no owner body gets; a null handle from preReserve means no capacity. */
        public static final class Reservation {

            static final Reservation NOOP = new Reservation(null, 0L, "", 0L, 0L, 0L);
            final Object owner;
            final long sequence;
            final String worldId;
            final long worldIncarnation;
            final long blockPos;
            final long generation;
            boolean used;

            Reservation(Object owner, long sequence, String worldId, long worldIncarnation,
                        long blockPos, long generation) {
                this.owner = owner;
                this.sequence = sequence;
                this.worldId = worldId;
                this.worldIncarnation = worldIncarnation;
                this.blockPos = blockPos;
                this.generation = generation;
            }

            /** Whether this is the no-op handle of a host path with no owner body. */
            public boolean noop() {
                return this == NOOP;
            }

            /** The per-execution reservation id; zero for the no-op handle. */
            public long sequence() {
                return sequence;
            }
        }
    }

    public static boolean trace() {
        return Boolean.getBoolean(TRACE_PROPERTY);
    }

    static int lastSelected() {
        return lastSelected;
    }
}
