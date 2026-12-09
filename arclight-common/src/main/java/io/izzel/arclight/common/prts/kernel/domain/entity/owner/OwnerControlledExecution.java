/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.commit.CommitController;
import io.izzel.arclight.common.prts.kernel.commit.CommitTicket;
import io.izzel.arclight.common.prts.kernel.commit.EffectStore;
import io.izzel.arclight.common.prts.kernel.domain.entity.CancelToken;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/** One begun controlled write whose body runs on a worker: the persistent record that owns the
 * ticket, the real body result and the owner hand-off until the terminal is written. A worker
 * future being done only means the body node ended; this record stays responsible for the owner
 * finish or fault and for the save/stop fence. */
final class OwnerControlledExecution implements GenericCancel {

    /** The stages a controlled body passes; only OWNER_DONE and ABANDONED end the responsibility. */
    enum Stage {
        BEGUN,
        BODY_RUNNING,
        EFFECT_ENTERED,
        BODY_RETURNED,
        OWNER_DONE,
        ABANDONED
    }

    /** Standalone witness kept for unit tests; production records implement {@link GenericCancel}
     * directly to avoid per-row wrapper allocations. */
    static final class EffectWitness implements GenericCancel {

        private volatile boolean cancelled;
        private volatile boolean effectPossible;

        @Override
        public boolean cancelled() {
            return cancelled;
        }

        @Override
        public synchronized boolean cancel() {
            if (cancelled) {
                return false;
            }
            cancelled = true;
            return true;
        }

        @Override
        public synchronized void markEffectPossible() {
            if (cancelled && !effectPossible) {
                throw new java.util.concurrent.CancellationException(
                    "controlled body cancelled before its first effect");
            }
            effectPossible = true;
        }

        @Override
        public boolean effectPossible() {
            return effectPossible;
        }
    }

    private volatile boolean witnessCancelled;
    private volatile boolean witnessEffectPossible;

    @Override
    public boolean cancelled() {
        return witnessCancelled;
    }

    @Override
    public synchronized boolean cancel() {
        if (witnessCancelled) {
            return false;
        }
        witnessCancelled = true;
        return true;
    }

    @Override
    public synchronized void markEffectPossible() {
        if (witnessCancelled && !witnessEffectPossible) {
            throw new java.util.concurrent.CancellationException(
                "controlled body cancelled before its first effect");
        }
        witnessEffectPossible = true;
    }

    @Override
    public boolean effectPossible() {
        return witnessEffectPossible;
    }

    private static final Object PENDING_LOCK = new Object();
    private static OwnerControlledExecution pendingHead;
    private static OwnerControlledExecution pendingTail;
    private static int pendingSize;
    private static final ThreadLocal<OwnerControlledExecution> WAITING = new ThreadLocal<>();

    private static final java.util.concurrent.atomic.AtomicIntegerFieldUpdater<OwnerControlledExecution>
        LATE_SCHEDULED = java.util.concurrent.atomic.AtomicIntegerFieldUpdater.newUpdater(
            OwnerControlledExecution.class, "lateScheduled");

    private OwnerControlledExecution prevPending;
    private OwnerControlledExecution nextPending;
    private boolean inPending;

    final ServerThreadOwnerPhase.DeferredRow row;
    final OwnerControlledWrite.Admission admission;
    final CommitTicket ticket;
    final GenericCancel witness = this;
    /** Lazily allocated bounded point-of-interest capacity collector; null while POI capacity
     * tracking is off so hot entity waves avoid per-row collector allocations. */
    EntityEffectPayload.PoiCapacityPrefixes.Collector poiCapacity;

    java.util.List<String> poiTokens() {
        return poiCapacity == null ? java.util.List.of() : poiCapacity.tokens();
    }
    private volatile int lateScheduled;
    int entityId;
    Class<?> entityClass;
    boolean hasPortal;

    volatile Stage stage = Stage.BEGUN;
    volatile boolean ownerWaiting;
    volatile CommitTicket.Outcome outcome;
    volatile String effectRow;
    volatile Throwable bodyFailure;
    volatile Throwable cleanupFailure;
    volatile OwnerWorkerSideEffects sideEffects;
    volatile OwnerBodyLease retainedLease;
    volatile OwnerBodyLease publishingLease;
    /** Whether this row's owner completion (not the native pump) releases {@link #publishingLease}
     * after the effect is archived. A native row releases its own lease inside its completion, so
     * the owner must not release it a second time. */
    volatile boolean ownerSettlesPublishing;
    volatile WorkerPool.GenericHandle handle;

    OwnerControlledExecution(ServerThreadOwnerPhase.DeferredRow row,
                             OwnerControlledWrite.Admission admission, CommitTicket ticket) {
        this.row = row;
        this.admission = admission;
        this.ticket = ticket;
    }

    static void register(OwnerControlledExecution record) {
        synchronized (PENDING_LOCK) {
            if (record.inPending) {
                return;
            }
            record.inPending = true;
            record.prevPending = pendingTail;
            record.nextPending = null;
            if (pendingTail != null) {
                pendingTail.nextPending = record;
            } else {
                pendingHead = record;
            }
            pendingTail = record;
            pendingSize++;
        }
    }

    /** Registers a slice of non-null execution records under one lock acquisition. */
    static void registerBatch(OwnerControlledExecution[] records, int from, int to) {
        synchronized (PENDING_LOCK) {
            for (int i = from; i < to; i++) {
                OwnerControlledExecution record = records[i];
                if (record == null || record.inPending) {
                    continue;
                }
                record.inPending = true;
                record.prevPending = pendingTail;
                record.nextPending = null;
                if (pendingTail != null) {
                    pendingTail.nextPending = record;
                } else {
                    pendingHead = record;
                }
                pendingTail = record;
                pendingSize++;
            }
        }
    }

    static void retire(OwnerControlledExecution record) {
        if (record.retainedLease == null && record.publishingLease == null) {
            synchronized (PENDING_LOCK) {
                unlinkLocked(record);
            }
        }
    }

    /** Retires a batch of settled execution records under one lock acquisition. */
    static void retireBatch(java.util.List<OwnerControlledExecution> records) {
        synchronized (PENDING_LOCK) {
            for (int i = 0, len = records.size(); i < len; i++) {
                OwnerControlledExecution record = records.get(i);
                if (record.retainedLease == null && record.publishingLease == null) {
                    unlinkLocked(record);
                }
            }
        }
    }

    private static void unlinkLocked(OwnerControlledExecution record) {
        if (!record.inPending) {
            return;
        }
        record.inPending = false;
        OwnerControlledExecution prev = record.prevPending;
        OwnerControlledExecution next = record.nextPending;
        if (prev != null) {
            prev.nextPending = next;
        } else {
            pendingHead = next;
        }
        if (next != null) {
            next.prevPending = prev;
        } else {
            pendingTail = prev;
        }
        record.prevPending = null;
        record.nextPending = null;
        pendingSize--;
    }

    static boolean anyPending() {
        synchronized (PENDING_LOCK) {
            return pendingSize > 0;
        }
    }

    static boolean blocksNextBatch() {
        synchronized (PENDING_LOCK) {
            for (OwnerControlledExecution record = pendingHead; record != null;
                 record = record.nextPending) {
                if (!record.settledIsolation()) {
                    return true;
                }
            }
            return false;
        }
    }

    boolean settledIsolation() {
        // The original actor stays isolated after its physical body and owner terminal have closed.
        return stage == Stage.OWNER_DONE && retainedLease != null && publishingLease == null
            && cleanupFailure == null && (handle == null || handle.future().isDone());
    }

    static int pendingCount() {
        synchronized (PENDING_LOCK) {
            return pendingSize;
        }
    }

    static boolean hasIsolatedFault() {
        synchronized (PENDING_LOCK) {
            for (OwnerControlledExecution record = pendingHead; record != null;
                 record = record.nextPending) {
                // A right carried by an unknown effect stays isolated; a terminal that was stored but
                // still holds a publication right (or a cleanup fault) is an unresolved publication.
                if (record.retainedLease != null
                    || (record.stage == Stage.OWNER_DONE
                        && (record.cleanupFailure != null || record.publishingLease != null))) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Releases the publication right the ordinary worker retained through the owner terminal and
     * host replay. Runs only after the effect is archived (or the ticket is abandoned), and only
     * for a row that asked the owner to settle its right; a native row releases its own. A refused
     * release keeps the right as a retained isolation instead of silently dropping it. */
    void settlePublishing() {
        if (!ownerSettlesPublishing) {
            return;
        }
        ownerSettlesPublishing = false;
        OwnerBodyLease lease = publishingLease;
        publishingLease = null;
        if (lease == null) {
            return;
        }
        try {
            lease.release();
        } catch (RuntimeException | Error failure) {
            retainedLease = lease;
            try {
                lease.isolate();
            } catch (RuntimeException | Error isolationFailure) {
                if (isolationFailure != failure) {
                    failure.addSuppressed(isolationFailure);
                }
            }
            throw failure;
        }
    }

    static java.util.List<OwnerControlledExecution> pendingInOrder(OwnerControlledExecution trigger) {
        java.util.List<OwnerControlledExecution> records = new java.util.ArrayList<>();
        synchronized (PENDING_LOCK) {
            for (OwnerControlledExecution record = pendingHead; record != null;
                 record = record.nextPending) {
                if (record.controller() == trigger.controller()
                    && record.ticket.batch().worldId().equals(trigger.ticket.batch().worldId())
                    && record.ticket.batch().domainId().equals(trigger.ticket.batch().domainId())) {
                    records.add(record);
                }
            }
        }
        records.sort(java.util.Comparator.comparingLong(
            (OwnerControlledExecution record) -> record.ticket.planSequence())
            .thenComparingInt(record -> record.ticket.position()));
        return records;
    }

    static void handOverPending(java.util.Collection<ServerThreadOwnerPhase.DeferredRow> rows) {
        doneWaiting();
        java.util.List<OwnerControlledExecution> snapshot;
        synchronized (PENDING_LOCK) {
            if (pendingSize == 0) {
                return;
            }
            snapshot = new java.util.ArrayList<>(pendingSize);
            for (OwnerControlledExecution record = pendingHead; record != null;
                 record = record.nextPending) {
                snapshot.add(record);
            }
        }
        Set<ServerThreadOwnerPhase.DeferredRow> selected =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        selected.addAll(rows);
        for (int i = 0; i < snapshot.size(); i++) {
            OwnerControlledExecution record = snapshot.get(i);
            if (selected.contains(record.row)) {
                record.witness.cancel();
                record.handOverOwnerWait();
            }
        }
    }

    static void waiting(OwnerControlledExecution record) {
        record.ownerWaiting = true;
        WAITING.set(record);
    }

    static void doneWaiting() {
        WAITING.remove();
    }

    void endOwnerWait() {
        ownerWaiting = false;
    }

    void handOverOwnerWait() {
        endOwnerWait();
        if (handle != null) {
            handle.future().whenComplete((ignored, failure) -> {
                if (failure != null && bodyFailure == null && outcome == null) {
                    bodyFailure = failure;
                }
                scheduleLateCompletion();
            });
            if (handle.future().isDone()) {
                ServerThreadOwnerPhase.completeLateControlled(this);
            }
        }
    }

    void scheduleLateCompletion() {
        if (!ownerWaiting && (handle == null || handle.future().isDone())
            && stage != Stage.OWNER_DONE && stage != Stage.ABANDONED
            && LATE_SCHEDULED.compareAndSet(this, 0, 1)) {
            OwnerHostEventDispatch.enqueueCompletion(
                () -> ServerThreadOwnerPhase.completeLateControlled(this));
        }
    }

    static boolean waitingOnThisThread() {
        return WAITING.get() != null;
    }

    CommitController controller() {
        return admission.controller();
    }

    /** Pre-binds the prefix collector to the exact effect slot of the ticket, on the coordinator
     * thread before the body runs. No room is taken here: each mutation later grows that slot through
     * the store's own synchronized reserve, which rejects a slot that already ended. */
    void bindPoiCapacity() {
        if (ticket == null || admission == null
            || !io.izzel.arclight.common.prts.kernel.domain.entity.ownership.EntityTickOwnership
                .poiEnabled()) {
            return;
        }
        CommitController controller = admission.controller();
        EffectStore store = controller == null ? null : controller.reservations().store();
        if (store != null) {
            EntityEffectPayload.PoiCapacityPrefixes.Collector collector = poiCapacity;
            if (collector == null) {
                collector = new EntityEffectPayload.PoiCapacityPrefixes.Collector();
                poiCapacity = collector;
            }
            collector.bind(store, ticket.effectSlot(), ticket.batch().worldId(),
                ticket.identity().worldEpoch());
        }
    }
}
