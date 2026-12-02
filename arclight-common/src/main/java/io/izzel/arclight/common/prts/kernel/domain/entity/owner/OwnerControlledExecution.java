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
final class OwnerControlledExecution {

    /** The stages a controlled body passes; only OWNER_DONE and ABANDONED end the responsibility. */
    enum Stage {
        BEGUN,
        BODY_RUNNING,
        EFFECT_ENTERED,
        BODY_RETURNED,
        OWNER_DONE,
        ABANDONED
    }

    /** The real body's monotone effect witness, written by the worker immediately before the first
     * controlled write and never by a default token method. */
    static final class EffectWitness implements GenericCancel {

        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final AtomicBoolean effectPossible = new AtomicBoolean();

        @Override
        public boolean cancelled() {
            return cancelled.get();
        }

        @Override
        public synchronized boolean cancel() {
            return cancelled.compareAndSet(false, true);
        }

        @Override
        public synchronized void markEffectPossible() {
            if (cancelled.get() && !effectPossible.get()) {
                throw new java.util.concurrent.CancellationException(
                    "controlled body cancelled before its first effect");
            }
            effectPossible.set(true);
        }

        @Override
        public boolean effectPossible() {
            return effectPossible.get();
        }
    }

    private static final Set<OwnerControlledExecution> PENDING = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<OwnerControlledExecution> WAITING = new ThreadLocal<>();

    final ServerThreadOwnerPhase.DeferredRow row;
    final OwnerControlledWrite.Admission admission;
    final CommitTicket ticket;
    final EffectWitness witness = new EffectWitness();
    /** The bounded point-of-interest capacity prefixes this execution really reached. It is bound, on
     * the coordinator thread before the body, to the exact effect slot of {@link #ticket}; the body
     * then only grows that slot through the store's own monitor. */
    final EntityEffectPayload.PoiCapacityPrefixes.Collector poiCapacity =
        new EntityEffectPayload.PoiCapacityPrefixes.Collector();
    final AtomicBoolean lateScheduled = new AtomicBoolean();

    volatile Stage stage = Stage.BEGUN;
    volatile boolean ownerWaiting;
    volatile CommitTicket.Outcome outcome;
    volatile String effectRow;
    volatile Throwable bodyFailure;
    volatile Throwable cleanupFailure;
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
        PENDING.add(record);
    }

    static void retire(OwnerControlledExecution record) {
        if (record.retainedLease == null && record.publishingLease == null) {
            PENDING.remove(record);
        }
    }

    static boolean anyPending() {
        return !PENDING.isEmpty();
    }

    static boolean blocksNextBatch() {
        for (OwnerControlledExecution record : PENDING) {
            if (!record.settledIsolation()) {
                return true;
            }
        }
        return false;
    }

    boolean settledIsolation() {
        // The original actor stays isolated after its physical body and owner terminal have closed.
        return stage == Stage.OWNER_DONE && retainedLease != null && publishingLease == null
            && cleanupFailure == null && (handle == null || handle.future().isDone());
    }

    static int pendingCount() {
        return PENDING.size();
    }

    static boolean hasIsolatedFault() {
        for (OwnerControlledExecution record : PENDING) {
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
        for (OwnerControlledExecution record : PENDING) {
            if (record.controller() == trigger.controller()
                && record.ticket.batch().worldId().equals(trigger.ticket.batch().worldId())
                && record.ticket.batch().domainId().equals(trigger.ticket.batch().domainId())) {
                records.add(record);
            }
        }
        records.sort(java.util.Comparator.comparingLong(
            (OwnerControlledExecution record) -> record.ticket.planSequence())
            .thenComparingInt(record -> record.ticket.position()));
        return records;
    }

    static void handOverPending(java.util.Collection<ServerThreadOwnerPhase.DeferredRow> rows) {
        doneWaiting();
        Set<ServerThreadOwnerPhase.DeferredRow> selected =
            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        selected.addAll(rows);
        for (OwnerControlledExecution record : PENDING) {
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
            && lateScheduled.compareAndSet(false, true)) {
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
            poiCapacity.bind(store, ticket.effectSlot(), ticket.batch().worldId(),
                ticket.identity().worldEpoch());
        }
    }
}
