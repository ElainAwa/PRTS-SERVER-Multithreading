/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import java.util.concurrent.atomic.AtomicLong;

/**
 * The lifecycle identity one real point-of-interest record owns. The whole state is one immutable
 * snapshot replaced under the occurrence lock, so a reader never sees a half-updated bind/retire.
 * A bind names a real world and a positive incarnation once; an empty world, a zero incarnation, a
 * retired record or an exhausted generation refuses it. The generation is only an authorization
 * witness, never a resource key. The capacity fields describe what the record's own native mutator
 * really did: the first completion snapshots the count, a later completion advances the revision
 * only on a real change, and a failed callback leaves the capacity unknown until an explicit
 * recovery. The lock covers only this snapshot, never the native callback.
 */
public final class PoiRecordOccurrence {

    private static final AtomicLong GENERATIONS = new AtomicLong();
    private static volatile boolean generationsExhausted;

    /** One consistent view of the occurrence; the wiring reads it once for a combined decision. */
    public record Snapshot(String worldId, long incarnation, long generation, long stateRevision,
                           int lastFreeTickets, boolean capacityObserved, boolean capacityFailed,
                           boolean revisionSaturated, boolean retired) {

        public boolean bound() {
            return worldId != null;
        }

        public boolean capacityKnown() {
            return capacityObserved && !capacityFailed;
        }
    }

    private Snapshot state = new Snapshot(null, 0L, 0L, 0L, 0, false, false, false, false);

    public synchronized Snapshot snapshot() {
        return state;
    }

    /**
     * Binds the occurrence to one actual identity once. A null or empty world, a non-positive
     * incarnation, a retired record, an exhausted generation or a different installed identity all
     * refuse; the same installed identity is idempotent.
     */
    public synchronized boolean bind(String worldId, long incarnation) {
        if (state.retired() || worldId == null || worldId.isEmpty() || incarnation <= 0L) {
            return false;
        }
        if (state.worldId() != null) {
            return state.worldId().equals(worldId) && state.incarnation() == incarnation;
        }
        long next = nextGeneration();
        if (next == 0L) {
            return false;
        }
        state = new Snapshot(worldId, incarnation, next, state.stateRevision(),
            state.lastFreeTickets(), state.capacityObserved(), state.capacityFailed(),
            state.revisionSaturated(), false);
        return true;
    }

    /** One monotonic generation; exhaustion saturates into an invalid zero rather than wrapping. */
    private static long nextGeneration() {
        if (generationsExhausted) {
            return 0L;
        }
        long next = GENERATIONS.incrementAndGet();
        if (next <= 0L || next == Long.MAX_VALUE) {
            generationsExhausted = true;
            return 0L;
        }
        return next;
    }

    public synchronized boolean bound() {
        return state.bound();
    }

    public synchronized String worldId() {
        return state.worldId();
    }

    public synchronized long incarnation() {
        return state.incarnation();
    }

    public synchronized long generation() {
        return state.generation();
    }

    public synchronized long stateRevision() {
        return state.stateRevision();
    }

    public synchronized boolean revisionSaturated() {
        return state.revisionSaturated();
    }

    public synchronized int lastFreeTickets() {
        return state.lastFreeTickets();
    }

    public synchronized boolean capacityObserved() {
        return state.capacityObserved();
    }

    public synchronized boolean capacityKnown() {
        return state.capacityKnown();
    }

    /**
     * Records one native completion with the real resulting capacity. The first completion snapshots
     * the state without advancing the revision; a later one advances it only when the count really
     * changed. A prior failure stays unknown and is never silently cleared here.
     */
    public synchronized void noteCapacityObserved(int freeTickets) {
        Snapshot current = state;
        if (!current.capacityObserved()) {
            state = new Snapshot(current.worldId(), current.incarnation(), current.generation(),
                current.stateRevision(), freeTickets, true, current.capacityFailed(),
                current.revisionSaturated(), current.retired());
            return;
        }
        if (current.capacityFailed()) {
            state = new Snapshot(current.worldId(), current.incarnation(), current.generation(),
                current.stateRevision(), freeTickets, true, true,
                current.revisionSaturated(), current.retired());
            return;
        }
        if (freeTickets == current.lastFreeTickets()) {
            return;
        }
        boolean saturated = current.revisionSaturated();
        long revision = current.stateRevision();
        if (!saturated) {
            if (revision == Long.MAX_VALUE - 1L) {
                revision = Long.MAX_VALUE;
                saturated = true;
            } else {
                revision++;
            }
        }
        state = new Snapshot(current.worldId(), current.incarnation(), current.generation(),
            revision, freeTickets, true, false, saturated, current.retired());
    }

    /** Marks the capacity unknown after a failed callback; the flag is sticky. There is no silent
     * recovery: a later normal completion keeps it unknown. */
    public synchronized void markCapacityUnknown() {
        Snapshot current = state;
        state = new Snapshot(current.worldId(), current.incarnation(), current.generation(),
            current.stateRevision(), current.lastFreeTickets(), current.capacityObserved(), true,
            current.revisionSaturated(), current.retired());
    }

    /** Marks this object as no longer the live record. A pending right stays with the registry; it
     * is not cleared or converted into a clean state here. */
    public synchronized void retire() {
        Snapshot current = state;
        state = new Snapshot(current.worldId(), current.incarnation(), current.generation(),
            current.stateRevision(), current.lastFreeTickets(), current.capacityObserved(),
            current.capacityFailed(), current.revisionSaturated(), true);
    }

    public synchronized boolean retired() {
        return state.retired();
    }
}
