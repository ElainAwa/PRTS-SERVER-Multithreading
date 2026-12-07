/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.SharedRuntime;
import io.izzel.arclight.common.prts.kernel.auth.OwnerRegistry.WriteWaveRetention;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import io.izzel.arclight.common.prts.kernel.auth.WriteWaveBorrow;
import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.FrozenDeclarations;
import io.izzel.arclight.common.prts.kernel.config.OwnerScale;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeGoalStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeNeighborStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativePathStage;
import io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeWritePump;
import io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.jobs.JobGraph;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** Cross-seat parallel write wave over a sealed read wave's WriteWaveRetention. Independent actors
 * and distinct conflict components run concurrently on the shared worker pool while borrowing their
 * actor tokens from the wave retention; seats settle and publish in frozen seat order on the server
 * thread, with per-actor fault isolation instead of whole-wave poisoning. */
final class NativeParallelWriteWave {

    private static final long SLOT_DEADLINE_NANOS = TimeUnit.SECONDS.toNanos(5L);
    private static final GenericCancel NO_CANCEL = new GenericCancel() {
        @Override
        public boolean cancelled() {
            return false;
        }

        @Override
        public boolean cancel() {
            return false;
        }

        @Override
        public void markEffectPossible() {
        }

        @Override
        public boolean effectPossible() {
            return false;
        }
    };

    private record WaveSlot(int index, NativePumpRow pump, OwnerControlledExecution record,
                            CompletableFuture<Void> doneFuture, long deadlineNanos) {
    }

    private NativeParallelWriteWave() {
    }

    static NativeWritePump.Result run(SharedRuntime runtime, List<NativePumpRow> unorderedRows,
                                      WriteWaveRetention retention) {
        long startedAt = System.nanoTime();
        int count = unorderedRows.size();
        if (count == 0) {
            return new NativeWritePump.Result(false, 0, 0, 0L);
        }
        WorkerPool pool = runtime.pool();
        boolean parallelPartition = pool != null && pool.accepting() && pool.count() > 1
            && count >= 512;
        boolean alreadyOrdered = true;
        int prevSeat = Integer.MIN_VALUE;
        CommitController firstController = unorderedRows.get(0).admission().controller();
        boolean sameController = true;
        for (int i = 0; i < count; i++) {
            NativePumpRow row = unorderedRows.get(i);
            int seat = row.seat();
            if (seat < prevSeat) {
                alreadyOrdered = false;
            }
            prevSeat = seat;
            if (sameController && row.admission().controller() != firstController) {
                sameController = false;
            }
            if (!parallelPartition) {
                ServerThreadOwnerPhase.DeferredRow deferred = row.deferredRow();
                if (deferred.level().getRandom() instanceof OwnerSharedRandomSource shared) {
                    shared.prepareOwnerRow(deferred.level(), deferred.entity(), "entity");
                }
            }
        }
        List<NativePumpRow> seats;
        if (alreadyOrdered) {
            seats = unorderedRows;
        } else {
            List<NativeWritePump.Row> sorted = NativeWritePump.seatOrder(unorderedRows);
            seats = new ArrayList<>(count);
            for (NativeWritePump.Row row : sorted) {
                seats.add((NativePumpRow) row);
            }
            firstController = seats.get(0).admission().controller();
        }
        NativeWritePartitioner.Partition partition = NativeWritePartitioner.partition(seats, pool);
        AtomicBoolean[] componentFaulted = new AtomicBoolean[count];
        for (int i = 0; i < count; i++) {
            int root = partition.componentIds()[i];
            if (componentFaulted[root] == null) {
                componentFaulted[root] = new AtomicBoolean();
            }
        }
        int window = OwnerScale.window(pool == null ? 0 : pool.count(),
            pool == null ? 0 : pool.spec().queueCap());
        int chunkSize = pool == null || pool.count() <= 1 ? 1
            : Math.max(1, Math.min(16, count / (pool.count() * 4)));
        MinecraftServer server = seats.get(0).deferredRow().level().getServer();
        int maxWaveTasks = pool == null ? 1 : pool.count() * 2;
        boolean useFullWave = chunkSize > 1 && sameController && pool != null && pool.accepting()
            && runtime.executor() != null
            && firstController.reservations().store().capacityRecords() >= count
            && firstController.reservations().store().capacityBytes() >= (long) count * 1024L
            && firstController.reservations().log().ringCapacity() >= count
            && maxWaveTasks <= pool.spec().queueCap();
        if (useFullWave) {
            try {
                return runFullWave(runtime, firstController, seats, partition, componentFaulted,
                    retention, server, chunkSize, startedAt);
            } finally {
                if (OwnerControlledExecution.anyPending()) {
                    List<ServerThreadOwnerPhase.DeferredRow> deferredRows = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        deferredRows.add(seats.get(i).deferredRow());
                    }
                    OwnerControlledExecution.handOverPending(deferredRows);
                }
            }
        }
        List<ServerThreadOwnerPhase.DeferredRow> deferredRows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            deferredRows.add(seats.get(i).deferredRow());
        }
        CompletableFuture<?>[] slotFutures = new CompletableFuture<?>[count];
        int batchGroup = Math.min(256, Math.max(1, window));
        int finishBatchCap = Math.min(256, Math.max(32, window));
        ArrayDeque<WaveSlot> inFlight = new ArrayDeque<>(window);
        List<OwnerControlledExecution> finishBatch = new ArrayList<>(finishBatchCap);
        List<NativePumpRow> finishPumps = new ArrayList<>(finishBatchCap);
        int begun = 0;
        int finished = 0;
        int pumped = 0;
        int refused = 0;
        boolean faulted = false;
        try {
            while (finished < count) {
                int room = window - inFlight.size();
                int group = Math.min(room, batchGroup);
                boolean fill = begun < count && room > 0
                    && (group >= batchGroup || inFlight.isEmpty() || begun + group >= count);
                if (fill) {
                    int end = Math.min(count, begun + Math.max(1, group));
                    int refusedInFill = beginRange(runtime, seats, partition, componentFaulted,
                        slotFutures, retention, inFlight, begun, end, chunkSize);
                    if (refusedInFill > 0) {
                        refused += refusedInFill;
                        finished += refusedInFill;
                        faulted = true;
                    }
                    begun = end;
                }
                WaveSlot head = inFlight.peekFirst();
                if (head == null) {
                    if (begun >= count) {
                        break;
                    }
                    continue;
                }
                while (!head.doneFuture().isDone()) {
                    int waitRoom = window - inFlight.size();
                    if (begun < count && waitRoom > 0
                        && (waitRoom >= batchGroup || begun + waitRoom >= count)) {
                        int waitEnd = Math.min(count, begun + Math.min(waitRoom, batchGroup));
                        int refusedInRefill = beginRange(runtime, seats, partition, componentFaulted,
                            slotFutures, retention, inFlight, begun, waitEnd, chunkSize);
                        if (refusedInRefill > 0) {
                            refused += refusedInRefill;
                            finished += refusedInRefill;
                            faulted = true;
                        }
                        begun = waitEnd;
                        continue;
                    }
                    OwnerReadDemand.service();
                    OwnerHostEventDispatch.service();
                    ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
                    if (System.nanoTime() > head.deadlineNanos()) {
                        head.record().witness.cancel();
                        head.pump().deferredRow().phase().terminal++;
                        throw new IllegalStateException(
                            "parallel native write did not answer before its deadline");
                    }
                    Thread.yield();
                }
                while (finishBatch.size() < finishBatchCap) {
                    WaveSlot ready = inFlight.peekFirst();
                    if (ready == null || !ready.doneFuture().isDone()) {
                        break;
                    }
                    inFlight.removeFirst();
                    finishBatch.add(ready.record());
                    finishPumps.add(ready.pump());
                }
                boolean batchClean;
                if (finishBatch.size() == 1) {
                    batchClean = ServerThreadOwnerPhase.completeControlledExecution(
                        finishBatch.get(0), true);
                } else {
                    batchClean = ServerThreadOwnerPhase.completeControlledExecutionBatch(
                        finishBatch, true);
                }
                if (!batchClean) {
                    faulted = true;
                }
                if (NativeNeighborStage.staged() > 0L || NativeGoalStage.staged() > 0L) {
                    for (NativePumpRow pump : finishPumps) {
                        NativeNeighborStage.discard(pump.stageKey());
                        NativeGoalStage.discard(pump.stageKey());
                    }
                }
                pumped += finishBatch.size();
                finished += finishBatch.size();
                finishBatch.clear();
                finishPumps.clear();
            }
        } finally {
            OwnerControlledExecution.handOverPending(deferredRows);
        }
        return new NativeWritePump.Result(faulted || retention.hasIsolatedDomains(),
            pumped, refused, System.nanoTime() - startedAt);
    }

    private static final class DagWaveRunner {
        final List<NativePumpRow> seats;
        final OwnerControlledExecution[] records;
        final WriteWaveRetention retention;
        final AtomicBoolean[] componentFaulted;
        final NativeWritePartitioner.Partition partition;
        final int[] compIds;
        final int[] succHead;
        final int[] succNext;
        final int[] succTarget;
        final AtomicInteger[] pendingDeps;
        final AtomicIntegerArray doneFlags;
        final AtomicInteger remainingActors;
        final int[] readyBuf;
        final int claimSize;
        final AtomicInteger readyCursor = new AtomicInteger();
        final java.util.concurrent.ConcurrentLinkedQueue<Integer> unlockedDeps =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
        volatile int readyPublished;
        volatile boolean allPublished;

        DagWaveRunner(List<NativePumpRow> seats,
                      OwnerControlledExecution[] records, WriteWaveRetention retention,
                      AtomicBoolean[] componentFaulted, NativeWritePartitioner.Partition partition,
                      int[] compIds, int[] succHead,
                      int[] succNext, int[] succTarget, AtomicInteger[] pendingDeps,
                      AtomicIntegerArray doneFlags, AtomicInteger remainingActors, int claimSize) {
            this.seats = seats;
            this.records = records;
            this.retention = retention;
            this.componentFaulted = componentFaulted;
            this.partition = partition;
            this.compIds = compIds;
            this.succHead = succHead;
            this.succNext = succNext;
            this.succTarget = succTarget;
            this.pendingDeps = pendingDeps;
            this.doneFlags = doneFlags;
            this.remainingActors = remainingActors;
            this.readyBuf = new int[seats.size()];
            this.claimSize = Math.max(1, claimSize);
        }

        private int claimReadyChunk(int[] out) {
            while (true) {
                int pub = readyPublished;
                int cur = readyCursor.get();
                int avail = pub - cur;
                if (avail <= 0) {
                    return 0;
                }
                int want = avail > 1024 ? out.length : (avail > 256 ? Math.min(2, out.length) : 1);
                int take = Math.min(want, avail);
                if (readyCursor.compareAndSet(cur, cur + take)) {
                    for (int i = 0; i < take; i++) {
                        out[i] = readyBuf[cur + i];
                    }
                    return take;
                }
            }
        }

        void runWorkerLoop() {
            WorkerPool.PrtsWorkerThread wt =
                Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread t ? t : null;
            if (wt != null) {
                wt.clearChunkCache();
            }
            OwnerBodyMarker.enter();
            WriteWaveBorrow borrowScope = null;
            try {
                borrowScope = WriteWaveBorrow.begin(retention);
                int[] claim = new int[claimSize];
                int idleSpins = 0;
                while (true) {
                    Integer dep = unlockedDeps.poll();
                    if (dep != null) {
                        idleSpins = 0;
                        executeWithChain(dep);
                        continue;
                    }
                    int taken = claimReadyChunk(claim);
                    if (taken > 0) {
                        idleSpins = 0;
                        for (int k = 0; k < taken; k++) {
                            executeWithChain(claim[k]);
                        }
                        continue;
                    }
                    if (allPublished && remainingActors.get() == 0) {
                        return;
                    }
                    if (idleSpins < 64) {
                        idleSpins++;
                        Thread.onSpinWait();
                    } else {
                        java.util.concurrent.locks.LockSupport.parkNanos(15_000L);
                    }
                }
            } finally {
                if (wt != null) {
                    wt.chunkDemandActive = false;
                    wt.clearChunkCache();
                }
                if (borrowScope != null) {
                    WriteWaveBorrow.end(borrowScope);
                }
                OwnerBodyMarker.exit();
            }
        }

        private void executeWithChain(int startIdx) {
            int cur = startIdx;
            while (cur >= 0) {
                executeOne(cur);
                int next = -1;
                for (int e = succHead[cur]; e != -1; e = succNext[e]) {
                    int succ = succTarget[e];
                    if (pendingDeps[succ].decrementAndGet() == 0) {
                        if (next == -1) {
                            next = succ;
                        } else {
                            unlockedDeps.offer(succ);
                        }
                    }
                }
                cur = next;
            }
        }

        private void executeOne(int idx) {
            OwnerControlledExecution rec = records[idx];
            try {
                if (rec != null) {
                    runWorkerBodyInBorrow(seats.get(idx), rec, retention,
                        componentFaulted[compIds[idx]], partition.memberIdsFor(idx));
                }
            } catch (Throwable failure) {
                if (rec != null && rec.stage != OwnerControlledExecution.Stage.BODY_RETURNED) {
                    rec.bodyFailure = failure;
                    rec.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                    if (!rec.ownerWaiting) {
                        rec.scheduleLateCompletion();
                    }
                }
            } finally {
                doneFlags.set(idx, 1);
                remainingActors.decrementAndGet();
            }
        }
    }

    private static NativeWritePump.Result runFullWave(SharedRuntime runtime,
                                                      CommitController controller,
                                                      List<NativePumpRow> seats,
                                                      NativeWritePartitioner.Partition partition,
                                                      AtomicBoolean[] componentFaulted,
                                                      WriteWaveRetention retention,
                                                      MinecraftServer server, int chunkSize,
                                                      long startedAt) {
        int count = seats.size();
        var executor = runtime.executor();
        WorkerPool pool = runtime.pool();
        int workerCount = Math.max(1, pool.count());
        int[] compIds = partition.componentIds();
        int[] inDegree = partition.inDegree();
        int[] succHead = partition.succHead();
        int[] succNext = partition.succNext();
        int[] succTarget = partition.succTarget();
        AtomicInteger[] pendingDeps = new AtomicInteger[count];
        for (int i = 0; i < count; i++) {
            int deg = inDegree[i];
            if (deg > 0) {
                // +1 gate released by the server thread once beginControlBatch registers actor i.
                pendingDeps[i] = new AtomicInteger(deg + 1);
            }
        }
        OwnerControlledExecution[] records = new OwnerControlledExecution[count];
        AtomicIntegerArray doneFlags = new AtomicIntegerArray(count);
        AtomicInteger remainingActors = new AtomicInteger(count);
        int workersToSpawn = Math.min(workerCount, count);
        int claimSize = Math.min(4, Math.max(1, count / Math.max(1, workersToSpawn * 4)));
        DagWaveRunner runner = new DagWaveRunner(seats, records, retention, componentFaulted,
            partition, compIds, succHead, succNext, succTarget, pendingDeps, doneFlags,
            remainingActors, claimSize);
        int refused = 0;
        boolean faulted = false;
        WorkerPool.GenericHandle primaryHandle = null;
        int readyWrite = 0;
        int beginBatch = 256;
        int firstBatch = 256;
        int finishBatchCap = 512;
        int pumped = 0;
        int cursor = 0;
        List<OwnerControlledExecution> finishBatch = new ArrayList<>(finishBatchCap);
        List<NativePumpRow> finishPumps = new ArrayList<>(finishBatchCap);
        boolean poiEnabled = io.izzel.arclight.common.prts.kernel.domain.entity.ownership
            .EntityTickOwnership.poiEnabled();
        boolean traceOn = io.izzel.arclight.common.prts.kernel.commit.UpdateIdentityTrace.on();
        List<CommitTicket.ReserveRequest> requests = new ArrayList<>(beginBatch);
        CommitTicket[] fastTickets = new CommitTicket[Math.max(firstBatch, beginBatch)];
        try {
            for (int batchStart = 0; batchStart < count; ) {
                int step = batchStart == 0 ? firstBatch : beginBatch;
                int batchEnd = Math.min(count, batchStart + step);
                int batchLen = batchEnd - batchStart;
                requests.clear();
                for (int i = batchStart; i < batchEnd; i++) {
                    StageCounters.note("ownerBatchBody");
                    requests.add(seats.get(i).reserveRequest());
                }
                boolean fastAdmitted = batchLen > 1
                    && controller.beginControlBatchFast(requests, fastTickets);
                List<CommitController.BeginResult> begins =
                    fastAdmitted ? null : controller.beginControlBatch(requests);
                OwnerControlledExecution firstInBatch = null;
                int batchReadyStart = readyWrite;
                for (int i = batchStart; i < batchEnd; i++) {
                    NativePumpRow pump = seats.get(i);
                    CommitTicket ticket;
                    if (fastAdmitted) {
                        ticket = fastTickets[i - batchStart];
                    } else {
                        CommitController.BeginResult result = begins.get(i - batchStart);
                        if (!result.admitted()) {
                            ServerThreadOwnerPhase.noteBeginRefusal(pump.deferredRow(), result);
                            componentFaulted[compIds[i]].set(true);
                            refused++;
                            faulted = true;
                            if (inDegree[i] == 0 || pendingDeps[i].decrementAndGet() == 0) {
                                doneFlags.set(i, 1);
                                remainingActors.decrementAndGet();
                                for (int e = succHead[i]; e != -1; e = succNext[e]) {
                                    int succ = succTarget[e];
                                    if (pendingDeps[succ].decrementAndGet() == 0) {
                                        runner.unlockedDeps.offer(succ);
                                    }
                                }
                            }
                            continue;
                        }
                        ticket = result.ticket();
                    }
                    OwnerControlledExecution record = new OwnerControlledExecution(
                        pump.deferredRow(), pump.admission(), ticket);
                    if (poiEnabled) {
                        record.bindPoiCapacity();
                    }
                    record.ownerWaiting = true;
                    if (traceOn) {
                        ServerThreadOwnerPhase.traceTicket(record.row, record.ticket);
                    }
                    records[i] = record;
                    if (firstInBatch == null) {
                        firstInBatch = record;
                    }
                    if (primaryHandle != null) {
                        record.handle = primaryHandle;
                    }
                    boolean readyNow = inDegree[i] == 0 || pendingDeps[i].decrementAndGet() == 0;
                    if (readyNow) {
                        runner.readyBuf[readyWrite++] = i;
                    }
                }
                // LPT priority within this batch: move multi-actor conflict chain roots ahead of
                // singletons so hot-entity components start immediately instead of stalling the tail.
                if (partition.conflictComponentCount() > 0 && readyWrite > batchReadyStart + 1) {
                    int insert = batchReadyStart;
                    for (int r = batchReadyStart; r < readyWrite; r++) {
                        int seatIdx = runner.readyBuf[r];
                        if (partition.componentSize(seatIdx) > 1) {
                            if (r != insert) {
                                runner.readyBuf[r] = runner.readyBuf[insert];
                                runner.readyBuf[insert] = seatIdx;
                            }
                            insert++;
                        }
                    }
                }
                OwnerControlledExecution.registerBatch(records, batchStart, batchEnd);
                // Release visibility of records[] and readyBuf[] to workers.
                runner.readyPublished = readyWrite;
                if (primaryHandle == null && firstInBatch != null) {
                    int spawned = 0;
                    String worldId = firstInBatch.admission.entry().seat().worldId();
                    long tick = firstInBatch.row.phase().tick;
                    long planSeq = firstInBatch.ticket.planSequence();
                    long baseTicketId = firstInBatch.ticket.ticketId();
                    OwnerControlledExecution.waiting(firstInBatch);
                    try {
                        for (int w = 0; w < workersToSpawn; w++) {
                            String taskKey = "entity-native-worker:" + baseTicketId + ":" + w;
                            JobGraph.Node node = new JobGraph.Node(1L, taskKey, 1L, worldId, taskKey,
                                0, List.of(), List.of(), 0, "", "", List.of(), List.of(), List.of(),
                                ShareClass.ENTITY, JobDeclaration.SiteClass.PARALLEL, 0, 1, false,
                                firstInBatch.ticket.position(), tick);
                            WorkerPool.GenericHandle h = executor.executeSingle(node, tick, planSeq,
                                runner::runWorkerLoop);
                            if (h != null) {
                                if (primaryHandle == null) {
                                    primaryHandle = h;
                                }
                                spawned++;
                            } else {
                                break;
                            }
                        }
                    } catch (RuntimeException | Error rejected) {
                        OwnerControlledExecution.doneWaiting();
                        if (spawned == 0) {
                            for (int i = batchStart; i < batchEnd; i++) {
                                OwnerControlledExecution rec = records[i];
                                if (rec == null) {
                                    continue;
                                }
                                records[i] = null;
                                componentFaulted[compIds[i]].set(true);
                                rec.endOwnerWait();
                                rec.stage = OwnerControlledExecution.Stage.ABANDONED;
                                try {
                                    ServerThreadOwnerPhase.abandonPreEffect(rec.ticket,
                                        rec.controller(), "cohort-refused");
                                } catch (IllegalStateException invariant) {
                                    invariant.addSuppressed(rejected);
                                    throw invariant;
                                }
                                ServerThreadOwnerPhase.notePreEffectRefusal(rec.row);
                                doneFlags.set(i, 1);
                                remainingActors.decrementAndGet();
                                refused++;
                                faulted = true;
                            }
                            runner.allPublished = true;
                            return new NativeWritePump.Result(true, 0, refused,
                                System.nanoTime() - startedAt);
                        }
                    } finally {
                        OwnerControlledExecution.doneWaiting();
                    }
                    if (spawned == 0) {
                        for (int i = batchStart; i < batchEnd; i++) {
                            OwnerControlledExecution rec = records[i];
                            if (rec == null) {
                                continue;
                            }
                            records[i] = null;
                            componentFaulted[compIds[i]].set(true);
                            rec.endOwnerWait();
                            rec.stage = OwnerControlledExecution.Stage.ABANDONED;
                            ServerThreadOwnerPhase.abandonPreEffect(rec.ticket, rec.controller(),
                                "dispatch-refused");
                            ServerThreadOwnerPhase.notePreEffectRefusal(rec.row);
                            doneFlags.set(i, 1);
                            remainingActors.decrementAndGet();
                            refused++;
                            faulted = true;
                        }
                        runner.allPublished = true;
                        return new NativeWritePump.Result(true, 0, refused,
                            System.nanoTime() - startedAt);
                    }
                    for (int i = batchStart; i < batchEnd; i++) {
                        if (records[i] != null) {
                            records[i].handle = primaryHandle;
                        }
                    }
                }
                OwnerReadDemand.service();
                OwnerHostEventDispatch.service();
                ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
                // Interleave settling already-completed prefix rows with subsequent begins so live
                // ticket/slot maps stay L2-resident and the post-wave serial tail shrinks.
                if (cursor < batchEnd && doneFlags.get(cursor) != 0) {
                    int drained = drainReadyPrefix(cursor, batchEnd, records, doneFlags, seats,
                        finishBatch, finishPumps, finishBatchCap);
                    if (drained > 0) {
                        if (!finishBatch.isEmpty()) {
                            if (!settleFinishBatch(finishBatch, finishPumps)) {
                                faulted = true;
                            }
                            pumped += finishBatch.size();
                            finishBatch.clear();
                            finishPumps.clear();
                        }
                        cursor += drained;
                    }
                }
                batchStart = batchEnd;
            }
        } finally {
            runner.allPublished = true;
        }
        if (primaryHandle == null) {
            Integer dep;
            while ((dep = runner.unlockedDeps.poll()) != null) {
                runner.executeWithChain(dep);
            }
        }
        long activeDeadline = System.nanoTime() + SLOT_DEADLINE_NANOS;
        long spinStart = 0L;
        while (cursor < count) {
            int drained = drainReadyPrefix(cursor, count, records, doneFlags, seats,
                finishBatch, finishPumps, finishBatchCap);
            if (drained > 0) {
                if (!finishBatch.isEmpty()) {
                    if (!settleFinishBatch(finishBatch, finishPumps)) {
                        faulted = true;
                    }
                    pumped += finishBatch.size();
                    finishBatch.clear();
                    finishPumps.clear();
                }
                cursor += drained;
                spinStart = 0L;
                continue;
            }
            OwnerReadDemand.service();
            OwnerHostEventDispatch.service();
            ServerThreadOwnerPhase.drainWorkerSupportQueue(server);
            if (remainingActors.get() == 0) {
                continue;
            }
            long now = System.nanoTime();
            if (now > activeDeadline) {
                for (int i = cursor; i < count; i++) {
                    if (records[i] != null && doneFlags.get(i) == 0) {
                        records[i].witness.cancel();
                        seats.get(i).deferredRow().phase().terminal++;
                        break;
                    }
                }
                throw new IllegalStateException(
                    "parallel native write did not answer before its deadline");
            }
            if (spinStart == 0L) {
                spinStart = now;
                Thread.onSpinWait();
            } else if (now - spinStart < 300_000L) {
                Thread.onSpinWait();
            } else {
                java.util.concurrent.locks.LockSupport.parkNanos(25_000L);
            }
        }
        return new NativeWritePump.Result(faulted || retention.hasIsolatedDomains(),
            pumped, refused, System.nanoTime() - startedAt);
    }

    private static int drainReadyPrefix(int cursor, int count, OwnerControlledExecution[] records,
                                        AtomicIntegerArray doneFlags,
                                        List<NativePumpRow> seats,
                                        List<OwnerControlledExecution> finishBatch,
                                        List<NativePumpRow> finishPumps, int finishBatchCap) {
        int start = cursor;
        while (cursor < count && finishBatch.size() < finishBatchCap) {
            if (doneFlags.get(cursor) == 0) {
                break;
            }
            OwnerControlledExecution rec = records[cursor];
            if (rec != null) {
                finishBatch.add(rec);
                finishPumps.add(seats.get(cursor));
            }
            cursor++;
        }
        return cursor - start;
    }

    private static boolean settleFinishBatch(List<OwnerControlledExecution> finishBatch,
                                             List<NativePumpRow> finishPumps) {
        if (finishBatch.isEmpty()) {
            return true;
        }
        boolean batchClean = finishBatch.size() == 1
            ? ServerThreadOwnerPhase.completeControlledExecution(finishBatch.get(0), true)
            : ServerThreadOwnerPhase.completeControlledExecutionBatch(finishBatch, true);
        if (NativeNeighborStage.staged() > 0L || NativeGoalStage.staged() > 0L) {
            for (NativePumpRow pump : finishPumps) {
                NativeNeighborStage.discard(pump.stageKey());
                NativeGoalStage.discard(pump.stageKey());
            }
        }
        return batchClean;
    }

    private static int beginRange(SharedRuntime runtime, List<NativePumpRow> seats,
                                  NativeWritePartitioner.Partition partition,
                                  AtomicBoolean[] componentFaulted,
                                  CompletableFuture<?>[] slotFutures,
                                  WriteWaveRetention retention,
                                  ArrayDeque<WaveSlot> inFlight, int begin, int end,
                                  int chunkSize) {
        int count = end - begin;
        List<CommitTicket.ReserveRequest> requests = new ArrayList<>(count);
        for (int i = begin; i < end; i++) {
            StageCounters.note("ownerBatchBody");
            requests.add(seats.get(i).admission().request());
        }
        CommitController firstController = seats.get(begin).admission().controller();
        boolean sameController = true;
        for (int i = begin + 1; i < end; i++) {
            if (seats.get(i).admission().controller() != firstController) {
                sameController = false;
                break;
            }
        }
        List<CommitController.BeginResult> begins;
        if (sameController) {
            begins = firstController.beginControlBatch(requests);
        } else {
            begins = new ArrayList<>(count);
            for (int i = begin; i < end; i++) {
                OwnerControlledWrite.Admission admission = seats.get(i).admission();
                begins.add(admission.controller().beginControl(admission.request()));
            }
        }
        WorkerPool pool = runtime.pool();
        var executor = runtime.executor();
        boolean poolAvailable = pool != null && pool.accepting() && executor != null;
        int refused = 0;
        int[] chunkIndices = chunkSize > 1 ? new int[chunkSize] : null;
        NativePumpRow[] chunkPumps = chunkSize > 1 ? new NativePumpRow[chunkSize] : null;
        OwnerControlledExecution[] chunkRecords = chunkSize > 1 ? new OwnerControlledExecution[chunkSize] : null;
        AtomicBoolean[] chunkFaults = chunkSize > 1 ? new AtomicBoolean[chunkSize] : null;
        int chunkLen = 0;
        for (int i = begin; i < end; i++) {
            NativePumpRow pump = seats.get(i);
            CommitController.BeginResult result = begins.get(i - begin);
            if (!result.admitted()) {
                ServerThreadOwnerPhase.noteBeginRefusal(pump.deferredRow(), result);
                refused++;
                continue;
            }
            CommitTicket ticket = result.ticket();
            OwnerControlledWrite.Admission admission = pump.admission();
            ServerThreadOwnerPhase.DeferredRow row = pump.deferredRow();
            if (!poolAvailable) {
                ServerThreadOwnerPhase.abandonPreEffect(ticket, admission.controller(), "pool-unavailable");
                ServerThreadOwnerPhase.notePreEffectRefusal(row);
                refused++;
                continue;
            }
            int compId = partition.componentIds()[i];
            AtomicBoolean compFaultFlag = componentFaulted[compId];
            int predIndex = partition.predecessorIndex()[i];
            CompletableFuture<?> predFuture = predIndex >= 0 ? slotFutures[predIndex] : null;
            boolean readyIndependent = predFuture == null || predFuture.isDone();
            if (chunkSize > 1 && readyIndependent) {
                if (compFaultFlag.get()) {
                    ServerThreadOwnerPhase.abandonPreEffect(ticket, admission.controller(),
                        "component-predecessor-faulted");
                    ServerThreadOwnerPhase.notePreEffectRefusal(row);
                    refused++;
                    continue;
                }
                OwnerControlledExecution record = new OwnerControlledExecution(row, admission, ticket);
                record.bindPoiCapacity();
                chunkIndices[chunkLen] = i;
                chunkPumps[chunkLen] = pump;
                chunkRecords[chunkLen] = record;
                chunkFaults[chunkLen] = compFaultFlag;
                chunkLen++;
                if (chunkLen == chunkSize) {
                    refused += flushChunk(executor, chunkIndices, chunkPumps, chunkRecords,
                        chunkFaults, chunkLen, slotFutures, retention, inFlight);
                    chunkLen = 0;
                }
                continue;
            }
            if (chunkLen > 0) {
                // Preserve strict seat order in inFlight and publish predecessor futures before chaining.
                refused += flushChunk(executor, chunkIndices, chunkPumps, chunkRecords,
                    chunkFaults, chunkLen, slotFutures, retention, inFlight);
                chunkLen = 0;
            }
            WaveSlot slot = dispatchSlot(runtime, i, pump, ticket, partition,
                componentFaulted, slotFutures, retention);
            if (slot == null) {
                refused++;
                continue;
            }
            slotFutures[i] = slot.doneFuture();
            inFlight.addLast(slot);
        }
        if (chunkLen > 0) {
            refused += flushChunk(executor, chunkIndices, chunkPumps, chunkRecords,
                chunkFaults, chunkLen, slotFutures, retention, inFlight);
        }
        return refused;
    }

    private static int flushChunk(
            io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
            int[] indices, NativePumpRow[] pumps, OwnerControlledExecution[] records,
            AtomicBoolean[] faultFlags, int len, CompletableFuture<?>[] slotFutures,
            WriteWaveRetention retention, ArrayDeque<WaveSlot> inFlight) {
        NativePumpRow[] batchPumps = java.util.Arrays.copyOf(pumps, len);
        OwnerControlledExecution[] batchRecords = java.util.Arrays.copyOf(records, len);
        AtomicBoolean[] batchFaults = java.util.Arrays.copyOf(faultFlags, len);
        OwnerControlledExecution firstRecord = batchRecords[0];
        String worldId = firstRecord.admission.entry().seat().worldId();
        String chunkKey = "entity-native-chunk:" + firstRecord.ticket.ticketId();
        JobGraph.Node node = new JobGraph.Node(1L, chunkKey, 1L, worldId, chunkKey, 0,
            List.of(), List.of(), 0, "", "", List.of(), List.of(), List.of(),
            ShareClass.ENTITY, JobDeclaration.SiteClass.PARALLEL, 0, 1, false,
            firstRecord.ticket.position(), firstRecord.row.phase().tick);
        for (int k = 0; k < len; k++) {
            batchRecords[k].ownerWaiting = true;
        }
        OwnerControlledExecution.waiting(firstRecord);
        WorkerPool.GenericHandle handle;
        try {
            handle = executor.executeSingle(node, firstRecord.row.phase().tick,
                firstRecord.ticket.planSequence(),
                () -> runWorkerChunk(batchPumps, batchRecords, retention, batchFaults));
        } catch (RuntimeException | Error rejected) {
            OwnerControlledExecution.doneWaiting();
            for (int k = 0; k < len; k++) {
                OwnerControlledExecution rec = batchRecords[k];
                rec.endOwnerWait();
                rec.stage = OwnerControlledExecution.Stage.ABANDONED;
                try {
                    ServerThreadOwnerPhase.abandonPreEffect(rec.ticket, rec.controller(), "cohort-refused");
                } catch (IllegalStateException invariant) {
                    invariant.addSuppressed(rejected);
                    throw invariant;
                }
                ServerThreadOwnerPhase.notePreEffectRefusal(rec.row);
            }
            return len;
        }
        OwnerControlledExecution.doneWaiting();
        if (handle == null) {
            for (int k = 0; k < len; k++) {
                OwnerControlledExecution rec = batchRecords[k];
                rec.endOwnerWait();
                rec.stage = OwnerControlledExecution.Stage.ABANDONED;
                ServerThreadOwnerPhase.abandonPreEffect(rec.ticket, rec.controller(), "dispatch-refused");
                ServerThreadOwnerPhase.notePreEffectRefusal(rec.row);
            }
            return len;
        }
        CompletableFuture<Void> chunkFuture = handle.future();
        long deadline = System.nanoTime() + SLOT_DEADLINE_NANOS;
        for (int k = 0; k < len; k++) {
            OwnerControlledExecution rec = batchRecords[k];
            rec.handle = handle;
            OwnerControlledExecution.register(rec);
            ServerThreadOwnerPhase.traceTicket(rec.row, rec.ticket);
            int idx = indices[k];
            slotFutures[idx] = chunkFuture;
            inFlight.addLast(new WaveSlot(idx, batchPumps[k], rec, chunkFuture, deadline));
        }
        return 0;
    }

    private static void runWorkerChunk(NativePumpRow[] pumps, OwnerControlledExecution[] records,
                                       WriteWaveRetention retention, AtomicBoolean[] faultFlags) {
        OwnerBodyMarker.enter();
        WriteWaveBorrow borrowScope = null;
        int index = 0;
        try {
            borrowScope = WriteWaveBorrow.begin(retention);
            for (; index < pumps.length; index++) {
                runWorkerBodyInBorrow(pumps[index], records[index], retention, faultFlags[index],
                    null);
            }
        } catch (Throwable failure) {
            for (int k = index; k < records.length; k++) {
                OwnerControlledExecution rec = records[k];
                if (rec.stage != OwnerControlledExecution.Stage.BODY_RETURNED) {
                    rec.bodyFailure = failure;
                    rec.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                    if (!rec.ownerWaiting) {
                        rec.scheduleLateCompletion();
                    }
                }
            }
        } finally {
            if (borrowScope != null) {
                WriteWaveBorrow.end(borrowScope);
            }
            OwnerBodyMarker.exit();
        }
    }

    private static WaveSlot dispatchSlot(SharedRuntime runtime, int index, NativePumpRow pump,
                                         CommitTicket ticket,
                                         NativeWritePartitioner.Partition partition,
                                         AtomicBoolean[] componentFaulted,
                                         CompletableFuture<?>[] slotFutures,
                                         WriteWaveRetention retention) {
        OwnerControlledWrite.Admission admission = pump.admission();
        CommitController controller = admission.controller();
        ServerThreadOwnerPhase.DeferredRow row = pump.deferredRow();
        WorkerPool pool = runtime.pool();
        var executor = runtime.executor();
        if (pool == null || !pool.accepting() || executor == null) {
            ServerThreadOwnerPhase.abandonPreEffect(ticket, controller, "pool-unavailable");
            ServerThreadOwnerPhase.notePreEffectRefusal(row);
            return null;
        }
        OwnerControlledExecution record = new OwnerControlledExecution(row, admission, ticket);
        record.bindPoiCapacity();
        String worldId = admission.entry().seat().worldId();
        String bodyKey = "entity-native-write:" + ticket.ticketId() + ":body";
        JobGraph.Node node = new JobGraph.Node(1L, bodyKey, 1L, worldId, bodyKey, 0,
            List.of(), List.of(), 0, "", "", List.of(), List.of(), List.of(),
            ShareClass.ENTITY, JobDeclaration.SiteClass.PARALLEL, 0, 1, false,
            ticket.position(), row.phase().tick);
        int compId = partition.componentIds()[index];
        AtomicBoolean compFaultFlag = componentFaulted[compId];
        int predIndex = partition.predecessorIndex()[index];
        CompletableFuture<?> predFuture = predIndex >= 0 ? slotFutures[predIndex] : null;
        OwnerControlledExecution.waiting(record);
        CompletableFuture<Void> doneFuture;
        if (predFuture == null || predFuture.isDone()) {
            if (compFaultFlag.get()) {
                OwnerControlledExecution.doneWaiting();
                record.endOwnerWait();
                record.stage = OwnerControlledExecution.Stage.ABANDONED;
                ServerThreadOwnerPhase.abandonPreEffect(ticket, controller, "component-predecessor-faulted");
                ServerThreadOwnerPhase.notePreEffectRefusal(row);
                return null;
            }
            int[] compMembers = partition.memberIdsFor(index);
            WorkerPool.GenericHandle handle = submitToExecutor(executor, node, row, ticket, pump,
                record, retention, compFaultFlag, compMembers, controller);
            if (handle == null) {
                return null;
            }
            record.handle = handle;
            doneFuture = handle.future();
        } else {
            // Conflict-component follower waits on its frozen-seat predecessor without blocking
            // the server thread or any unrelated independent actor.
            CompletableFuture<Void> chained = new CompletableFuture<>();
            predFuture.whenComplete((ignored, err) -> {
                if (compFaultFlag.get() || record.witness.cancelled()) {
                    // Pre-effect cancellation: leave bodyFailure null so settlement abandons the
                    // unstarted ticket cleanly without rethrowing into unrelated siblings.
                    record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                    chained.complete(null);
                    return;
                }
                try {
                    WorkerPool.GenericHandle handle = executor.executeSingle(node,
                        row.phase().tick, ticket.planSequence(),
                        () -> runWorkerBody(pump, record, retention, compFaultFlag,
                            partition.memberIdsFor(index)));
                    if (handle == null) {
                        record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                        chained.complete(null);
                        return;
                    }
                    record.handle = handle;
                    handle.future().whenComplete((v, failure) -> chained.complete(null));
                } catch (Throwable failure) {
                    record.bodyFailure = failure;
                    record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                    chained.complete(null);
                }
            });
            doneFuture = chained;
        }
        OwnerControlledExecution.doneWaiting();
        OwnerControlledExecution.register(record);
        ServerThreadOwnerPhase.traceTicket(row, ticket);
        return new WaveSlot(index, pump, record, doneFuture,
            System.nanoTime() + SLOT_DEADLINE_NANOS);
    }

    private static WorkerPool.GenericHandle submitToExecutor(
            io.izzel.arclight.common.prts.kernel.generic.GenericJobExecutor executor,
            JobGraph.Node node, ServerThreadOwnerPhase.DeferredRow row, CommitTicket ticket,
            NativePumpRow pump, OwnerControlledExecution record, WriteWaveRetention retention,
            AtomicBoolean compFaultFlag, int[] compMembers, CommitController controller) {
        try {
            WorkerPool.GenericHandle handle = executor.executeSingle(node, row.phase().tick,
                ticket.planSequence(),
                () -> runWorkerBody(pump, record, retention, compFaultFlag, compMembers));
            if (handle == null) {
                OwnerControlledExecution.doneWaiting();
                record.endOwnerWait();
                record.stage = OwnerControlledExecution.Stage.ABANDONED;
                ServerThreadOwnerPhase.abandonPreEffect(ticket, controller, "dispatch-refused");
                ServerThreadOwnerPhase.notePreEffectRefusal(row);
                return null;
            }
            return handle;
        } catch (RuntimeException | Error rejected) {
            OwnerControlledExecution.doneWaiting();
            record.endOwnerWait();
            try {
                ServerThreadOwnerPhase.abandonPreEffect(ticket, controller, "cohort-refused");
            } catch (IllegalStateException invariant) {
                invariant.addSuppressed(rejected);
                throw invariant;
            }
            ServerThreadOwnerPhase.notePreEffectRefusal(row);
            return null;
        }
    }

    private static void runWorkerBody(NativePumpRow pump, OwnerControlledExecution record,
                                      WriteWaveRetention retention, AtomicBoolean compFaultFlag,
                                      int[] compMembers) {
        OwnerBodyMarker.enter();
        WriteWaveBorrow borrowScope = null;
        try {
            borrowScope = WriteWaveBorrow.begin(retention);
            runWorkerBodyInBorrow(pump, record, retention, compFaultFlag, compMembers);
        } catch (Throwable failure) {
            if (record.stage != OwnerControlledExecution.Stage.BODY_RETURNED) {
                record.bodyFailure = failure;
                record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                if (!record.ownerWaiting) {
                    record.scheduleLateCompletion();
                }
            }
        } finally {
            if (borrowScope != null) {
                WriteWaveBorrow.end(borrowScope);
            }
            OwnerBodyMarker.exit();
        }
    }

    private static void runWorkerBodyInBorrow(NativePumpRow pump, OwnerControlledExecution record,
                                              WriteWaveRetention retention,
                                              AtomicBoolean compFaultFlag,
                                              int[] componentMembers) {
        record.stage = OwnerControlledExecution.Stage.BODY_RUNNING;
        ServerThreadOwnerPhase.DeferredRow row = record.row;
        String worldId = record.admission.entry().seat().worldId();
        String frozenDomain = record.admission.entry().nodeKey();
        try {
            if (record.witness.cancelled() || compFaultFlag.get()) {
                record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
                return;
            }
            FrozenDeclarations.Entry entry = record.admission.entry();
            if (!record.ticket.batch().worldId().equals(entry.seat().worldId())
                || !record.ticket.batch().domainId().equals(entry.seat().domainId())
                || !record.ticket.batch().nodeKey().equals(entry.nodeKey())
                || record.ticket.identity().effectRef()
                    != record.admission.published().effectRef()) {
                throw new IllegalStateException("a worker ticket does not match its declaration");
            }
            OwnerUnitPermit.enter(worldId);
            if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
                wt.chunkDemandActive = true;
            }
        } catch (Throwable failure) {
            record.bodyFailure = failure;
            record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
            record.scheduleLateCompletion();
            return;
        }
        EntityEffectPayload.PoiCapacityPrefixes.Collector priorPoi =
            EntityEffectPayload.PoiCapacityPrefixes.activate(record.poiCapacity);
        try {
            EntityUpdateProgramContext.begin(
                ServerThreadOwnerPhase.programIdentity(row.phase(), row.entity()));
            OwnerBodyLease lease = null;
            long scope = 0L;
            boolean scopeStarted = false;
            boolean boundPath = false;
            boolean boundNeighbours = false;
            boolean boundGoals = false;
            Throwable cleanup = null;
            try {
                lease = OwnerBodyLease.acquire(row.level(), row.entity(), row.phase().tick,
                    row.hostStep(), frozenDomain);
                if (lease != null) {
                    lease.enablePerDomainIsolation();
                }
                scope = EntityTickOwnership.beginOwnerBodyScope(row.entity(),
                    ServerThreadOwnerPhase.poiIdentity(row.phase(), row.entity()));
                scopeStarted = true;
                record.stage = OwnerControlledExecution.Stage.EFFECT_ENTERED;
                record.witness.markEffectPossible();
                OwnerRandomContext.enter(row.level(), row.entity(), "entity");
                OwnerWorkerSideEffects priorFx = OwnerWorkerSideEffects.bind(row.entity(),
                    componentMembers);
                EntityEffectPayload.Snapshot before = ServerThreadOwnerPhase.captureRow(row);
                boundPath = pump.terrain() != null && NativePumpRow.stages(pump.staged(),
                    pump.ordinary(), pump.staged() && pump.ordinary() && pump.hasDelayedRecomputation());
                if (boundPath) {
                    NativePathStage.bind(pump.pathRequest(), pump.stagedPath(), pump.ordinary(),
                        pump.terrain());
                }
                if (NativeNeighborStage.staged() > 0L || NativeGoalStage.staged() > 0L) {
                    String stageKey = pump.stageKey();
                    boundNeighbours = NativeNeighborStage.has(stageKey);
                    if (boundNeighbours) {
                        NativeNeighborStage.bind(stageKey);
                    }
                    boundGoals = NativeGoalStage.has(stageKey);
                    if (boundGoals) {
                        NativeGoalStage.bind(stageKey);
                    }
                }
                boolean executed;
                try {
                    executed = ServerThreadOwnerPhase.runWalkBody(row);
                } finally {
                    record.sideEffects = OwnerWorkerSideEffects.unbind(priorFx);
                    OwnerRandomContext.exit();
                }
                String result = executed ? "PUBLISHED" : "FAILED";
                String changed = EntityEffectPayload.changedValues(before,
                    ServerThreadOwnerPhase.captureRow(row));
                net.minecraft.world.entity.Entity entity = row.entity();
                record.entityId = entity.getId();
                record.entityClass = entity.getClass();
                record.hasPortal = entity.portalProcess != null;
                record.effectRow = EntityEffectPayload.row(entity.getUUID(), result, changed,
                    record.poiTokens());
                record.outcome = executed
                    ? new CommitTicket.Outcome(CommitTicket.Terminal.PUBLISHED, "entity-tick",
                        List.of(record.effectRow), 1, "")
                    : new CommitTicket.Outcome(CommitTicket.Terminal.FAILED, "entity-tick",
                        List.of(record.effectRow), 0, "");
                record.outcome.precomputeCharge();
            } catch (Throwable failure) {
                EntityAdmissionPolicy.quarantineOnWorkerFailure(row.entity(), failure);
                record.bodyFailure = failure;
                if (record.effectRow == null) {
                    record.effectRow = EntityEffectPayload.row(row.entity().getUUID(), "PARTIAL",
                        "unverified", record.poiTokens());
                }
            } finally {
                if (boundGoals) {
                    try {
                        NativeGoalStage.take();
                    } catch (Throwable t) {
                        cleanup = appendFailure(cleanup, t);
                    }
                }
                if (boundNeighbours) {
                    try {
                        NativeNeighborStage.take();
                    } catch (Throwable t) {
                        cleanup = appendFailure(cleanup, t);
                    }
                }
                if (boundPath) {
                    try {
                        NativePathStage.unbind();
                    } catch (Throwable t) {
                        cleanup = appendFailure(cleanup, t);
                    }
                }
                if (scopeStarted) {
                    try {
                        EntityTickOwnership.endOwnerBodyScope(scope);
                    } catch (Throwable t) {
                        cleanup = appendFailure(cleanup, t);
                    }
                }
                try {
                    if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
                        wt.chunkDemandActive = false;
                    }
                    OwnerUnitPermit.exit();
                } catch (Throwable t) {
                    cleanup = appendFailure(cleanup, t);
                }
                boolean retain = record.witness.effectPossible()
                    && (record.bodyFailure != null || cleanup != null);
                if (retain) {
                    compFaultFlag.set(true);
                }
                if (lease != null) {
                    try {
                        if (retain) {
                            record.retainedLease = lease;
                            lease.isolate();
                        } else {
                            record.publishingLease = lease;
                            record.ownerSettlesPublishing = true;
                            lease.detach();
                        }
                    } catch (Throwable t) {
                        cleanup = appendFailure(cleanup, t);
                    }
                }
                if (cleanup != null) {
                    record.cleanupFailure = cleanup;
                }
            }
        } finally {
            EntityEffectPayload.PoiCapacityPrefixes.restore(priorPoi);
            EntityUpdateProgramContext.end();
            record.stage = OwnerControlledExecution.Stage.BODY_RETURNED;
            if (!record.ownerWaiting) {
                record.scheduleLateCompletion();
            }
        }
    }

    private static Throwable appendFailure(Throwable first, Throwable next) {
        if (first == null) {
            return next;
        }
        if (first != next) {
            first.addSuppressed(next);
        }
        return first;
    }
}
