/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The one holder that mints a ticket: the place the frozen plan gave a line, a ring slot and the
 * room of its terminal record are taken before the first side effect, and only this holder ends one.
 * Every control operation is confined to the owner thread. A refusal takes nothing back, while a
 * terminal the log refuses after the side effect leaves the item readable as still waiting. */
public final class CommitReservation {

    /** What one reservation did. A refusal says which check refused it. */
    public record ReserveResult(boolean admitted, RejectCode code, String diagnostic,
                                CommitTicket ticket) {
    }

    /** What one terminal did. */
    public record FinalizeResult(boolean finalized, RejectCode code, String diagnostic,
                                 CommitTicket.Terminal terminal, int successBatch, long unitCount) {
    }

    /** What one give-back did. */
    public record ReleaseResult(boolean released, String diagnostic) {
    }

    /** What one fault settlement did. */
    public record FaultResult(boolean settled, RejectCode code, String diagnostic, long ticketId,
                              long effectRef) {
    }

    /** What a reset of the lifecycle did: how many reservations were voided, and how many lines
     * were publishing and were left alone. */
    public record ResetResult(int voided, int publishing) {
    }

    /** One entry of the bounded terminal ledger: every ticket that ended, with the state it ended
     * in and the units it published. */
    public record TerminalEntry(long ticketId, long effectRef, String state, long planSequence,
                                int position, int unitCount, int successBatch, String note) {
    }

    /** One settled fault: the ticket, the effect reference it kept, the place it held, the code it
     * was settled with and the refusal that had been waiting on it. */
    public record Fault(long ticketId, long effectRef, long planSequence, int position,
                        RejectCode code, String diagnostic, int attempts) {
    }

    private enum Phase {
        RESERVED,
        PUBLISHING,
        /** The side effect has run and the terminal line could not be written: the item waits for a
         * disposition instead of reading as a publish that never came back. */
        UNRECORDED,
        FINISHED
    }

    /** One item whose terminal line is not written: the ticket, the place it holds, why the record
     * was refused, how often it was tried and the log tick it started waiting at. The table is
     * bounded by the reservations still in flight, and an entry leaves it when the ticket ends. */
    public record Pending(long ticketId, long effectRef, long planSequence, int position,
                          RejectCode code, String diagnostic, int attempts, long sinceTick) {
    }

    /** What closing the holder did: the items it gave back, the ones whose side effect has run and
     * whose line is not written, and the ones still publishing. */
    public record CloseResult(int givenBack, int unrecorded, int publishing) {
    }

    private record Refusal(RejectCode code, String diagnostic) {
    }

    /** What one request was judged against: the refusal, or the freeze and range seal it was verified
     * in, carried out so the ticket holds them until its line is stored. */
    private record Judged(Refusal refusal, FrozenDeclarations declarations,
                          FrozenDeclarations.RangeSeal range) {

        static Judged refused(Refusal refusal) {
            return new Judged(refusal, FrozenDeclarations.none(), null);
        }
    }

    private static final int LEDGER_LIMIT = 64;

    private final CommitLog log;
    private final EffectStore store;
    private final CommitLog.OrderSource plans;
    private final CommitNamespaces.Namespace controller;
    private final CommitNamespaces.ResetEpochs epochs;
    private final VersionSource versionSource;
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<CommitTicket> tickets =
        new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    /** The held seat of each ticket, indexed so a place-held query does not scan every ticket in
     * the process-wide holder. A scale tick holds thousands of them at once. */
    /** One prefix cursor per plan: the earlier seats each begin already accounts for, read once
     * instead of walking the whole declaration table for every row. */
    private final Map<String, SeatPrefix> seatPrefixes = new HashMap<>();
    private String lastPrefixWorld;
    private String lastPrefixDomain;
    private SeatPrefix lastPrefix;

    /** The real state revision of one pair, read where a request is judged. A source that answers
     * {@link io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots#NOT_CARRIED} or another
     * number than the request names refuses it before any slot, room or side effect is taken. */
    @FunctionalInterface
    public interface VersionSource {

        long revisionOf(String worldId, String domainId);

        /** Moves the pair's state revision after a published line was stored, and answers the
         * revision the pair carries afterwards. A source that keeps the numbering it already had
         * does nothing and answers the declared absence, which leaves every judgement as before. */
        default long advance(String worldId, String domainId) {
            return io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED;
        }
    }
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Phase> phases =
        new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Pending> pendings =
        new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    /** What every ticket in flight owes: the freeze its seat was verified in. It is handed to the log
     * when the terminal line is stored and given up when the ticket is given back. */
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<IdentityWitness.Obligation>
        obligations = new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    private final Deque<TerminalEntry> ledger = new ArrayDeque<>();
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet finished =
        new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet(LEDGER_LIMIT + 8);
    /** The bounded record of settled faults: an obligation that could not be discharged stays
     * readable after its room and its ticket are gone. */
    private final Deque<Fault> faults = new ArrayDeque<>();
    private Thread ownerThread = Thread.currentThread();
    private java.util.concurrent.atomic.AtomicLong ticketIds =
        new java.util.concurrent.atomic.AtomicLong();
    private long reserveSuccess;
    private long finalized;
    private long released;
    private long publishedTotal;
    private long partialTotal;
    private long failedTotal;
    private long faultSettled;
    private long faultDeferred;
    private long faultEvicted;
    private long unitTotal;
    private long partialUnits;
    private long failedUnits;
    private long doubleFinalize;
    private long unknownTicket;
    private long crossLogRefusals;
    private long staleRefusals;
    private long offThreadRefusals;
    private long requestRefusals;
    private long reservationRefusals;
    private long resetVoided;
    private long resetDuringPublish;
    private long publishRefusals;
    private long ledgerEvicted;
    private long witnessRefusals;
    private long driftRefusals;
    private boolean closed;
    /** One frozen seat's real native terminal that left no controlled effect. It satisfies the
     * declared order prefix but is never read as a stored line: no effect, revision or success is
     * invented for it. */
    public record SeatDisposition(String worldId, String domainId, long planSequence, int position,
                                  String nodeKey, long instanceId, long worldEpoch,
                                  String freezeLifecycleKey, long freezeGeneration, String cause) {
    }

    /** The disposition a seat may carry at most once per lifecycle, freeze and seat place. */
    private record DispositionSlot(String lifecycleKey, long resetEpoch, String worldId,
                                   String domainId, long planSequence, int position) {
    }

    public record DispositionResult(boolean disposed, boolean duplicate, String diagnostic) {

        static DispositionResult refused(String diagnostic) {
            return new DispositionResult(false, false, diagnostic);
        }
    }

    private long consumedPublished;

    private final java.util.Map<DispositionSlot, SeatDisposition> seatDispositions =
        new java.util.LinkedHashMap<>();
    private long seatsDisposed;
    private long dispositionRefusals;

    /** Count of seats whose real native terminal was recorded without an effect. */
    public long seatsDisposed() {
        return seatsDisposed;
    }

    /** Count of questioned dispositions that had no complete, current seat to stand on. */
    public long dispositionRefusals() {
        return dispositionRefusals;
    }

    /**
     * Records that one declared seat ended in the host before any controlled effect: the row was
     * natively discarded or left, no ticket of it published and no effect prefix exists. The seat
     * must be the one this lifecycle's current freeze sealed; a seat already held, publishing or
     * stored is refused. The call is idempotent for the same seat and identity and refuses a second
     * identity or cause for the same place.
     */
    public DispositionResult disposeNoEffect(FrozenDeclarations declarations,
                                             FrozenDeclarations.Entry entry, String nativeCause) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return DispositionResult.refused("off-owner-thread");
        }
        if (closed) {
            return DispositionResult.refused("closed");
        }
        if (declarations == null || entry == null || entry.seat() == null
            || !FrozenDeclarations.SEALED.equals(declarations.state())
            || declarations.planSequence() != entry.seat().planSequence()
            || !declarations.freeze().declared() || !entry.bindingDeclared()) {
            dispositionRefusals++;
            return DispositionResult.refused("declaration-not-current");
        }
        String worldId = entry.seat().worldId();
        String domainId = entry.seat().domainId();
        if (!CommitLog.liveWorldEpoch(entry.worldEpoch())
            || log.identitySource().liveWorldEpoch(worldId) != entry.worldEpoch()) {
            dispositionRefusals++;
            return DispositionResult.refused("world-epoch-not-live");
        }
        long planSequence = entry.seat().planSequence();
        int position = entry.seat().position();
        if (log.placeSpent(worldId, domainId, planSequence, position)
            || log.placeHeld(worldId, domainId, planSequence, position)) {
            dispositionRefusals++;
            return DispositionResult.refused("seat-held-or-stored");
        }
        for (CommitTicket ticket : tickets.values()) {
            if (ticket.planSequence() != planSequence || ticket.position() != position
                || !ticket.batch().worldId().equals(worldId)
                || !ticket.batch().domainId().equals(domainId)) {
                continue;
            }
            Phase phase = phases.get(ticket.ticketId());
            if (phase != Phase.FINISHED) {
                dispositionRefusals++;
                return DispositionResult.refused("ticket-in-flight");
            }
        }
        DispositionSlot slot = new DispositionSlot(controller().lifecycleKey(), epochs.current(),
            worldId, domainId, planSequence, position);
        SeatDisposition held = seatDispositions.get(slot);
        String cause = nativeCause == null ? "" : nativeCause;
        if (held != null) {
            if (held.nodeKey().equals(entry.nodeKey()) && held.instanceId() == entry.instanceId()
                && held.worldEpoch() == entry.worldEpoch()
                && held.freezeLifecycleKey().equals(declarations.freeze().lifecycleKey())
                && held.freezeGeneration() == declarations.freeze().generation()
                && held.cause().equals(cause)) {
                return new DispositionResult(true, true, "already-disposed");
            }
            dispositionRefusals++;
            return DispositionResult.refused("seat-disposition-conflict");
        }
        seatDispositions.put(slot, new SeatDisposition(worldId, domainId, planSequence, position,
            entry.nodeKey(), entry.instanceId(), entry.worldEpoch(),
            declarations.freeze().lifecycleKey(), declarations.freeze().generation(), cause));
        accountSeat(declarations, worldId, domainId, planSequence, position);
        seatsDisposed++;
        return new DispositionResult(true, false, "disposed");
    }

    /** Whether this exact seat of this exact freeze already has a native no-effect terminal. */
    public boolean seatDisposed(FrozenDeclarations declarations, FrozenDeclarations.Entry entry) {
        if (declarations == null || entry == null || entry.seat() == null) {
            return false;
        }
        DispositionSlot slot = new DispositionSlot(controller().lifecycleKey(), epochs.current(),
            entry.seat().worldId(), entry.seat().domainId(), entry.seat().planSequence(),
            entry.seat().position());
        SeatDisposition held = seatDispositions.get(slot);
        return held != null && held.nodeKey().equals(entry.nodeKey())
            && held.instanceId() == entry.instanceId() && held.worldEpoch() == entry.worldEpoch()
            && held.freezeLifecycleKey().equals(declarations.freeze().lifecycleKey())
            && held.freezeGeneration() == declarations.freeze().generation();
    }


    public CommitReservation(CommitLog log, EffectStore store, CommitLog.OrderSource plans,
                             String ownerId, CommitNamespaces.ResetEpochs epochs) {
        this(log, store, plans, ownerId, epochs, null);
    }

    /** Creates the reservation with the real state revision source its requests are judged against.
     * A null source keeps the previous behaviour: the request's expected version is not compared with
     * a live resource revision. */
    /** The same holder over a ticket sequence shared with other shards of one commit chain. */
    public CommitReservation(CommitLog log, EffectStore store, CommitLog.OrderSource plans,
                             String ownerId, CommitNamespaces.ResetEpochs epochs,
                             VersionSource versionSource,
                             java.util.concurrent.atomic.AtomicLong ticketIds) {
        this(log, store, plans, ownerId, epochs, versionSource);
        if (ticketIds != null) {
            this.ticketIds = ticketIds;
        }
    }

    public CommitReservation(CommitLog log, EffectStore store, CommitLog.OrderSource plans,
                             String ownerId, CommitNamespaces.ResetEpochs epochs,
                             VersionSource versionSource) {
        this.log = log;
        this.store = store;
        this.plans = plans;
        this.epochs = epochs;
        this.versionSource = versionSource;
        this.controller = new CommitNamespaces.Namespace(ownerId, CommitNamespaces.Lifetimes.mint(),
            epochs.current(), CommitNamespaces.NO_THREAD);
    }

    /** Binds the thread every control operation of this holder must run on. The owner is not moved
     * while a reservation is in flight: the holder and the controller that judges by it must not end
     * up naming two threads. */
    public boolean bindOwnerThread(Thread thread) {
        if (!tickets.isEmpty()) {
            return false;
        }
        this.ownerThread = thread == null ? Thread.currentThread() : thread;
        return true;
    }

    public Thread ownerThread() {
        return ownerThread;
    }

    public boolean ownsThread() {
        return Thread.currentThread() == ownerThread;
    }

    /** The namespace of the current lifecycle. Every row of one tick asks for it; the epoch moves
     * only on a reset, so the value is built once per epoch and not once per request. */
    private long controllerEpoch = Long.MIN_VALUE;
    private CommitNamespaces.Namespace controllerValue;

    public CommitNamespaces.Namespace controller() {
        long epoch = epochs.current();
        if (controllerValue == null || controllerEpoch != epoch) {
            controllerValue = new CommitNamespaces.Namespace(controller.ownerId(),
                controller.lifetime(), epoch, CommitNamespaces.NO_THREAD);
            controllerEpoch = epoch;
        }
        return controllerValue;
    }

    /** Whether two namespaces name one lifecycle. The three components are compared first so the
     * common case (one controller for every row) builds no key; a differing component still falls
     * back to the key the reservation has always judged, so the answer is the one it always gave. */
    private static boolean sameLifecycle(CommitNamespaces.Namespace left,
                                         CommitNamespaces.Namespace right) {
        if (left.ownerId().equals(right.ownerId()) && left.lifetime() == right.lifetime()
            && left.resetEpoch() == right.resetEpoch()) {
            return true;
        }
        return left.lifecycleKey().equals(right.lifecycleKey());
    }

    /** Moves one published effect record into the published archive and frees its live room: the
     * line keeps the reference readable while the capacity is available for later rows. Only a
     * published terminal may be consumed; the caller runs on the owner thread. */
    public boolean consumePublished(CommitTicket ticket) {
        if (!ownsThread()) {
            offThreadRefusals++;
            return false;
        }
        if (ticket == null || ticket.identity() == null) {
            return false;
        }
        if (!store.consume(ticket.identity().effectRef())) {
            return false;
        }
        consumedPublished++;
        return true;
    }

    public long consumedPublished() {
        return consumedPublished;
    }

    public CommitLog log() {
        return log;
    }

    /** The reset generation of the lifecycle a reservation is minted under. */
    public long epoch() {
        return epochs.current();
    }

    /** Enters the next lifecycle. Called by the controller that reached the owner safe point: a
     * call from another thread is refused and counted, and the generation stays where it was. */
    public long advanceReset() {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return epochs.current();
        }
        return epochs.advance();
    }

    public EffectStore store() {
        return store;
    }

    /** Takes the place, the ring slot and the room, or none of them. */
    public ReserveResult reserve(CommitTicket.ReserveRequest request) {
        // A null request is an incomplete row, not a broken list: the batch answers the usual refusal.
        return reserveBatch(java.util.Collections.singletonList(request)).get(0);
    }

    /** Takes one ordered run of reservations: every row is judged before any seat is taken, the run's
     * seats of one pair are taken in one call when they rise in request order, and each row takes its
     * effect room and ticket in turn. A refusal of the bulk call leaves every seat to the per-row
     * order, so a partly filled ring still admits what it can. The answers are the ones the one-row
     * path gives, in request order. */
    public List<ReserveResult> reserveBatch(List<CommitTicket.ReserveRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }
        SeatRun run = inspect(requests);
        List<ReserveResult> answers = new ArrayList<>(requests.size());
        for (int index = 0; index < requests.size(); index++) {
            answers.add(run.admit(index));
        }
        return answers;
    }

    /** Judges a run and takes its seats, without taking any effect room or ticket yet: the caller
     * admits each row in turn, so a row that cannot start hands its room back before the next row
     * asks for one, exactly as one call per row would. */
    SeatRun inspect(List<CommitTicket.ReserveRequest> requests) {
        int count = requests.size();
        Judged[] judgeds = new Judged[count];
        ReserveResult[] decided = new ReserveResult[count];
        CommitLog.RingSlot[] slots = new CommitLog.RingSlot[count];
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals += count;
            for (int index = 0; index < count; index++) {
                decided[index] = new ReserveResult(false, RejectCode.COUNTER_MISSING,
                    "off-owner-thread", null);
            }
            return new SeatRun(requests, judgeds, decided, slots);
        }
        if (closed) {
            requestRefusals += count;
            for (int index = 0; index < count; index++) {
                decided[index] = new ReserveResult(false, RejectCode.QUEUE_CAP_EXCEEDED,
                    "lifecycle-closed", null);
            }
            return new SeatRun(requests, judgeds, decided, slots);
        }
        List<Integer> valid = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            CommitTicket.ReserveRequest request = requests.get(index);
            Judged judged = validate(request);
            if (judged.refusal() != null) {
                requestRefusals++;
                decided[index] = new ReserveResult(false, judged.refusal().code(),
                    judged.refusal().diagnostic(), null);
                continue;
            }
            if (!log.placeAscending(request.worldId(), request.domainId(), request.planSequence(),
                request.position())) {
                // The place the plan gave this line is one the pair has already passed: a reservation
                // for it could only end in a refusal, so none is taken.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-passed", null);
                continue;
            }
            if (log.placeSpent(request.worldId(), request.domainId(), request.planSequence(),
                request.position())) {
                // A stored line owns its seat: a second request for the same place cannot run twice.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-spent", null);
                continue;
            }
            if (log.placeHeld(request.worldId(), request.domainId(), request.planSequence(),
                request.position())) {
                // The seat is already handed to another reservation: running this effect would produce
                // a write the log cannot take, so the request is refused before anything moves.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-held", null);
                continue;
            }
            if (judged.declarations() != null) {
                FrozenDeclarations.Entry entry = judged.declarations().entryAt(
                    new FrozenDeclarations.Seat(request.worldId(), request.domainId(),
                        request.planSequence(), request.position()));
                if (entry != null && seatDisposed(judged.declarations(), entry)) {
                    // The seat already ended natively before any effect: running it now would invent
                    // a second terminal for one frozen place.
                    requestRefusals++;
                    decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                        "seat-cancelled", null);
                    continue;
                }
            }
            judgeds[index] = judged;
            valid.add(index);
        }
        seatRun(requests, valid, slots);
        return new SeatRun(requests, judgeds, decided, slots);
    }

    /** One judged run. Rows already refused carry their answer; every other row waits for
     * {@link SeatRun#admit(int)}, which takes its seat (if the run did not take it together), its
     * effect room and its ticket, in that order. */
    final class SeatRun {
        private final List<CommitTicket.ReserveRequest> requests;
        private final Judged[] judgeds;
        private final ReserveResult[] decided;
        private final CommitLog.RingSlot[] slots;

        private SeatRun(List<CommitTicket.ReserveRequest> requests, Judged[] judgeds,
                        ReserveResult[] decided, CommitLog.RingSlot[] slots) {
            this.requests = requests;
            this.judgeds = judgeds;
            this.decided = decided;
            this.slots = slots;
        }

        ReserveResult admit(int index) {
            ReserveResult already = decided[index];
            if (already != null) {
                return already;
            }
            CommitTicket.ReserveRequest request = requests.get(index);
            CommitLog.RingSlot slot = slots[index];
            if (slot == null) {
                if (log.placeHeld(request.worldId(), request.domainId(), request.planSequence(),
                    request.position())) {
                    // The judged pass ran before this row's seat was taken; a seat a sibling row
                    // took since then is the same refusal the one-row path gives at judging time.
                    requestRefusals++;
                    decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                        "duplicate-place", null);
                    return decided[index];
                }
                slot = log.reserveSlot(request.worldId(), request.domainId(),
                    request.planSequence(), request.position());
                if (slot == null) {
                    reservationRefusals++;
                    decided[index] = new ReserveResult(false, RejectCode.QUEUE_CAP_EXCEEDED,
                        "ring-room", null);
                    return decided[index];
                }
                slots[index] = slot;
            }
            Judged judged = judgeds[index];
            CommitTicket.Covered covered = covered(request);
            EffectStore.CapacityResult room = store.reserveCapacity(request.identity().effectRef(),
                covered.maxRecords(), covered.maxBytes());
            if (!room.admitted()) {
                log.releaseSlot(slot);
                reservationRefusals++;
                decided[index] = new ReserveResult(false, room.code() == null
                    ? RejectCode.QUEUE_CAP_EXCEEDED : room.code(), "effect-room", null);
                return decided[index];
            }
            CommitTicket ticket = new CommitTicket(ticketIds.incrementAndGet(), log.logLifetime(),
                new CommitLog.Batch(request.worldId(), request.domainId(), request.nodeKey(),
                    request.kind(), request.expectedVersion(), request.writeSetDigest(),
                    request.rows()),
                request.identity(), request.planSequence(), request.position(), slot,
                room.slot(), controller());
            tickets.put(ticket.ticketId(), ticket);
            accountSeat(judged.declarations(), request.worldId(), request.domainId(),
                request.planSequence(), request.position());
            phases.put(ticket.ticketId(), Phase.RESERVED);
            IdentityWitness.Obligation obligation =
                log.identitySource().oblige(judged.declarations());
            if (judged.range() != null) {
                obligation = IdentityWitness.combine(obligation,
                    log.identitySource().oblige(judged.range()));
            }
            obligations.put(ticket.ticketId(), obligation);
            reserveSuccess++;
            decided[index] = new ReserveResult(true, null, "reserved", ticket);
            return decided[index];
        }
    }

    /** Takes the run's seats in one call only when every valid row shares a pair and plan and its
     * places rise in request order; otherwise each row takes its seat when it is admitted. The floor
     * a bulk call leaves is then the first row's place, the same floor the per-row order has when
     * that row's turn comes. */
    private void seatRun(List<CommitTicket.ReserveRequest> requests, List<Integer> valid,
                         CommitLog.RingSlot[] slots) {
        if (valid.isEmpty()) {
            return;
        }
        CommitTicket.ReserveRequest first = requests.get(valid.get(0));
        int previous = Integer.MIN_VALUE;
        for (int index : valid) {
            CommitTicket.ReserveRequest request = requests.get(index);
            if (!request.worldId().equals(first.worldId())
                || !request.domainId().equals(first.domainId())
                || request.planSequence() != first.planSequence()
                || request.position() <= previous) {
                return;
            }
            previous = request.position();
        }
        List<Integer> positions = new ArrayList<>(valid.size());
        for (int index : valid) {
            positions.add(requests.get(index).position());
        }
        List<CommitLog.RingSlot> bulk = log.reserveSlots(first.worldId(), first.domainId(),
            first.planSequence(), positions);
        if (bulk == null) {
            return;
        }
        for (int at = 0; at < valid.size(); at++) {
            slots[valid.get(at)] = bulk.get(at);
        }
    }

    private Judged validate(CommitTicket.ReserveRequest request) {
        if (request == null || request.identity() == null || request.worldId() == null
            || request.domainId() == null || request.worldId().isEmpty() || request.domainId().isEmpty()
            || request.nodeKey() == null || request.nodeKey().isEmpty() || request.kind() == null) {
            return Judged.refused(new Refusal(RejectCode.COUNTER_MISSING, "request-incomplete"));
        }
        if (store.halted()) {
            return Judged.refused(new Refusal(RejectCode.QUEUE_CAP_EXCEEDED, "log-integrity-fault"));
        }
        CommitLog.Identity identity = request.identity();
        if (!identity.declaredTyped() || !CommitLog.supportedSchema(identity.schemaVersion())) {
            // A generation that is not live is not a missing column, and the two non-positive
            // generations are two names: the refusal says which, where it always was.
            String generation = CommitLog.worldEpochRefusal(identity.worldEpoch());
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH,
                generation.isEmpty() ? "identity-undeclared" : generation));
        }
        if (!CommitLog.liveWorldEpoch(identity.worldEpoch())) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "world-epoch-not-live"));
        }
        if (request.controller() == null
            || !sameLifecycle(request.controller(), controller())) {
            // The request names the lifecycle it is taken under. Whether the producer and the world
            // are really the ones this line writes to is a question only a bound host can answer, and
            // it is not asked here.
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "controller-namespace-mismatch"));
        }
        CommitLog.Resolved resolved = plans == null ? null
            : plans.resolve(request.worldId(), request.domainId(), request.nodeKey());
        if (resolved == null || resolved.planSequence() != request.planSequence()
            || resolved.position() != request.position()) {
            return Judged.refused(new Refusal(RejectCode.COMMIT_ORDER_VIOLATION, "plan-ref-mismatch"));
        }
        if (identity.authorizationGeneration() == CommitLog.NO_AUTHORIZATION_GENERATION) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "authorization-mismatch"));
        }
        if (versionSource != null) {
            // The authorization generation is checked against the grant record further down; the
            // request's expected version is a different clock - the resource state revision - and is
            // read here, before a slot or a room is taken.
            long revision = versionSource.revisionOf(request.worldId(), request.domainId());
            if (revision == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED
                || revision != request.expectedVersion()) {
                return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH,
                    "state-revision-mismatch"));
            }
        }
        // The seat is looked up after the plan reference was checked and before a slot or a room is
        // taken; the namespace agreement is asked of the holder's current controller.
        FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(request.worldId(),
            request.domainId(), resolved.planSequence(), resolved.position());
        FrozenDeclarations.RangeSeal range = log.identitySource().range(seat,
            identity.chunkPos());
        if (range == null && log.identitySource().hasRange(seat)) {
            // The seat published a range this request names no seal of: no entry-path attribution.
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "range-seal-missing"));
        }
        FrozenDeclarations sealed = log.identitySource().declarations(request.worldId(),
            request.domainId(), resolved.planSequence());
        IdentityWitness.Verdict witness = null;
        if (!request.prepared()) {
            witness = range != null
                ? IdentityWitness.verifyRange(range, resolved, request.worldId(), request.domainId(),
                    request.nodeKey(), identity, controller())
                : IdentityWitness.verify(sealed, resolved, request.worldId(), request.domainId(),
                    request.nodeKey(), identity, controller());
            if (!witness.accepted()) {
                witnessRefusals++;
                return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, witness.reason()));
            }
        }
        // A prepared request derives its identity from the frozen entry itself, so the witness was
        // already satisfied when the declaration was read; the entry existence and the drift checks
        // below still guard a stale or replaced freeze.
        if (log.instanceCollision(request.worldId(), request.domainId(), identity, range)) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "instance-collision"));
        }
        if (log.placeHeld(request.worldId(), request.domainId(), request.planSequence(),
            request.position())) {
            return Judged.refused(new Refusal(RejectCode.COMMIT_ORDER_VIOLATION, "duplicate-place"));
        }
        for (CommitTicket.Terminal terminal : TERMINALS) {
            EffectStore.Effect variant = request.variantOf(terminal);
            if (variant == null || variant.effectRef() != identity.effectRef()
                || EffectStore.normalizedRows(variant.rows()).size() != request.rows()) {
                return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "terminal-payload-mismatch"));
            }
        }
        // The source judgement: the record this plan's own grant published, read once for the pair
        // the request names. A record of another plan or of another lifecycle answers no value, and
        // the number the request wears has to be the number that record answered - the live slot
        // agreeing with the request proves nothing about which record the number came from. It
        // stands last among the judgements so that no refusal that used to be reported earlier is
        // now reported as a source refusal instead, and it still runs before any slot or room is
        // taken, which happens after this method returns.
        IdentityWitness.Authorization authorization = log.identitySource().liveAuthorization(
            request.planSequence(), request.controller(), request.worldId(), request.domainId(),
            request.nodeKey());
        if (!authorization.admitted()
            || authorization.source().generation() != identity.authorizationGeneration()) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "authorization-mismatch"));
        }
        return new Judged(null, sealed, range);
    }

    /** One charge base: the operation kind and the normalized content it was priced from. */
    private record ChargeKey(String operationKind, List<String> content) {
    }

    /** The base of each distinct variant shape, bounded so a tick full of distinct rows cannot grow
     * the table without end. The value is a pure function of the key. */
    private static final int CHARGE_BASE_CAP = 512;
    private static final java.util.concurrent.ConcurrentHashMap<ChargeKey, Long> CHARGE_BASES =
        new java.util.concurrent.ConcurrentHashMap<>();

    private static final CommitTicket.Terminal[] TERMINALS = CommitTicket.Terminal.values();

    /** The column every terminal and note adds, priced once: the labels are the fixed terminal
     * names and {@link CommitTicket#NOTES}, so each charge is a constant of that pair. */
    private static final long[][] OUTCOME_CHARGES = outcomeCharges();

    private static long[][] outcomeCharges() {
        long[][] charges = new long[TERMINALS.length][CommitTicket.NOTES.size()];
        for (CommitTicket.Terminal terminal : TERMINALS) {
            for (int note = 0; note < CommitTicket.NOTES.size(); note++) {
                String text = CommitTicket.NOTES.get(note);
                String label = text.isEmpty() ? terminal.name() : terminal.name() + "|" + text;
                charges[terminal.ordinal()][note] = EffectStore.outcomeCharge(label);
            }
        }
        return charges;
    }

    /** The bound the reservation charges: every terminal the line may report with every note its
     * outcome column may carry. The charge depends on the rows and operation kind, never on the
     * reference number, so the base is computed once per variant and reused while it is cached. */
    static CommitTicket.Covered covered(CommitTicket.ReserveRequest request) {
        long bytes = 0L;
        int records = 0;
        String prevOp = null;
        List<String> prevRows = null;
        long prevBase = 0L;
        int prevRecords = 0;
        for (CommitTicket.Terminal terminal : TERMINALS) {
            EffectStore.Effect variant = request.variantOf(terminal);
            String op = variant.operationKind();
            List<String> rawRows = variant.rows();
            long base;
            int variantRecords;
            if (prevOp != null && prevOp.equals(op) && prevRows.equals(rawRows)) {
                base = prevBase;
                variantRecords = prevRecords;
            } else {
                List<String> content = EffectStore.normalizedRows(rawRows);
                variantRecords = content.size();
                // The outcome only adds one column to a charge whose rest is fixed by the rows, so
                // the base is priced once per variant and each note only adds its own column.
                ChargeKey chargeKey = new ChargeKey(op, content);
                Long cachedBase = CHARGE_BASES.get(chargeKey);
                if (cachedBase != null) {
                    base = cachedBase;
                } else {
                    base = EffectStore.chargeBase(op, content);
                    if (CHARGE_BASES.size() < CHARGE_BASE_CAP) {
                        CHARGE_BASES.putIfAbsent(chargeKey, base);
                    }
                }
                prevOp = op;
                prevRows = rawRows;
                prevBase = base;
                prevRecords = variantRecords;
            }
            records = Math.max(records, variantRecords);
            for (long outcomeCharge : OUTCOME_CHARGES[terminal.ordinal()]) {
                bytes = Math.max(bytes, base + outcomeCharge);
            }
        }
        return new CommitTicket.Covered(records, (int) Math.min(Integer.MAX_VALUE, bytes));
    }

    /** Says that the side effect of this ticket is about to run. It runs on the owner thread like
     * every other control operation, for the handle this holder minted and for the lifecycle it was
     * minted under, and only where the pair may run it: a reservation whose place an earlier one of
     * the pair still holds does not start its side effect at all. Every refusal here leaves the
     * phases, the reservations and the places exactly where they were. */
    public boolean beginPublish(CommitTicket ticket) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return false;
        }
        if (ticket == null || tickets.get(ticket.ticketId()) != ticket) {
            unknownTicket++;
            return false;
        }
        if (ticket.logLifetime() != log.logLifetime() || ticket.effectSlot().storeId() != store.storeId()
            || ticket.controller().lifetime() != controller.lifetime()
            || ticket.controller().resetEpoch() != epochs.current()) {
            crossLogRefusals++;
            return false;
        }
        if (frozenValuesMoved(ticket)) {
            // The generations the line was frozen under are read again here and never written back:
            // a world that moved on or a grant that was retired refuses the start instead of the
            // frozen columns being replaced by today's values.
            driftRefusals++;
            return false;
        }
        if (versionSource != null) {
            // The state revision is a different clock from the grant generation: a resource that
            // moved between the reservation and the effect refuses the start, so the write never
            // runs against a state the reservation did not judge.
            long revision = versionSource.revisionOf(ticket.batch().worldId(),
                ticket.batch().domainId());
            if (revision == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED
                || revision != ticket.batch().expectedVersion()) {
                publishRefusals++;
                return false;
            }
        }
        if (phases.get(ticket.ticketId()) != Phase.RESERVED) {
            return false;
        }
        if (!log.placeRunnable(ticket.batch().worldId(), ticket.batch().domainId(),
            ticket.planSequence(), ticket.position())) {
            // An earlier place of this pair has not ended: the side effect of a later one waits for it
            // instead of running ahead of the line the ring is about to take.
            if (Boolean.getBoolean("arclight.prts.ownerPhaseTrace")) {
                System.out.println("[PRTS] begin-publish-refused place world="
                    + ticket.batch().worldId() + " domain=" + ticket.batch().domainId()
                    + " plan=" + ticket.planSequence() + " position=" + ticket.position());
            }
            publishRefusals++;
            return false;
        }
        if (earlierSeatPending(ticket)) {
            // The frozen plan declares a place before this one that neither carries a stored line nor
            // a reservation: the side effect of this place would pass that prefix, so it waits.
            if (Boolean.getBoolean("arclight.prts.ownerPhaseTrace")) {
                System.out.println("[PRTS] begin-publish-refused seat world="
                    + ticket.batch().worldId() + " domain=" + ticket.batch().domainId()
                    + " plan=" + ticket.planSequence() + " position=" + ticket.position());
            }
            publishRefusals++;
            return false;
        }
        phases.put(ticket.ticketId(), Phase.PUBLISHING);
        return true;
    }

    /** Whether the frozen plan declares a place before this ticket's place that neither a stored line
     * nor a held reservation accounts for. The prefix is read from the sealed declarations, so a plan
     * that does not number its places consecutively is still judged on the places it declared. */
    private boolean earlierSeatPending(CommitTicket ticket) {
        CommitLog.Identity identity = ticket.identity();
        if (identity == null || identity.schemaVersion() != CommitLog.SCHEMA_TYPED) {
            return false;
        }
        String worldId = ticket.batch().worldId();
        String domainId = ticket.batch().domainId();
        FrozenDeclarations declarations = log.identitySource().declarations(worldId, domainId,
            ticket.planSequence());
        if (declarations == null) {
            return false;
        }
        return seatPrefix(declarations, worldId, domainId, ticket.planSequence())
            .hasPendingBefore(ticket.position());
    }

    private SeatPrefix seatPrefix(FrozenDeclarations declarations, String worldId, String domainId,
                                  long planSequence) {
        if (lastPrefix != null && lastPrefix.declarations == declarations
            && worldId.equals(lastPrefixWorld) && domainId.equals(lastPrefixDomain)) {
            return lastPrefix;
        }
        // One prefix per world and domain, replaced when the freeze changes: a plan number in the
        // key would keep the whole declaration table of every tick alive until the next reset.
        String key = worldId + "\u0000" + domainId;
        SeatPrefix prefix = seatPrefixes.get(key);
        if (prefix == null || prefix.declarations != declarations) {
            prefix = new SeatPrefix(declarations, worldId, domainId, planSequence);
            seatPrefixes.put(key, prefix);
        }
        lastPrefixWorld = worldId;
        lastPrefixDomain = domainId;
        lastPrefix = prefix;
        return prefix;
    }

    private void accountSeat(FrozenDeclarations declarations, String worldId, String domainId,
                             long planSequence, int position) {
        if (declarations == null) {
            return;
        }
        seatPrefix(declarations, worldId, domainId, planSequence).account(position);
    }

    private void unaccountSeat(String worldId, String domainId, long planSequence, int position) {
        SeatPrefix prefix = lastPrefix != null && worldId.equals(lastPrefixWorld)
            && domainId.equals(lastPrefixDomain)
            ? lastPrefix : seatPrefixes.get(worldId + "\u0000" + domainId);
        if (prefix != null && prefix.planSequence == planSequence) {
            prefix.unaccount(position);
        }
    }

    /** The seats of one plan in position order with the prefix each begin has already accounted
     * for; a begin only has to advance from the first seat it has not accounted for. */
    private final class SeatPrefix {

        private final FrozenDeclarations declarations;
        private final long planSequence;
        private final int[] positions;
        private final FrozenDeclarations.Entry[] entries;
        private final boolean[] accounted;
        private int cursor;
        private int accountHint;

        private SeatPrefix(FrozenDeclarations declarations, String worldId, String domainId,
                           long planSequence) {
            this.declarations = declarations;
            this.planSequence = planSequence;
            List<FrozenDeclarations.Entry> matched = new ArrayList<>();
            boolean strictlyAscending = true;
            int prevPos = Integer.MIN_VALUE;
            for (FrozenDeclarations.Entry entry : declarations.entries()) {
                FrozenDeclarations.Seat seat = entry.seat();
                if (seat == null || seat.planSequence() != planSequence
                    || !seat.worldId().equals(worldId) || !seat.domainId().equals(domainId)) {
                    continue;
                }
                int pos = seat.position();
                if (pos <= prevPos) {
                    strictlyAscending = false;
                }
                prevPos = pos;
                matched.add(entry);
            }
            if (strictlyAscending) {
                int size = matched.size();
                this.positions = new int[size];
                this.entries = new FrozenDeclarations.Entry[size];
                this.accounted = new boolean[size];
                for (int index = 0; index < size; index++) {
                    FrozenDeclarations.Entry entry = matched.get(index);
                    this.positions[index] = entry.seat().position();
                    this.entries[index] = entry;
                    this.accounted[index] = accountsNow(index);
                }
            } else {
                TreeMap<Integer, FrozenDeclarations.Entry> ordered = new TreeMap<>();
                for (FrozenDeclarations.Entry entry : matched) {
                    ordered.putIfAbsent(entry.seat().position(), entry);
                }
                this.positions = new int[ordered.size()];
                this.entries = new FrozenDeclarations.Entry[ordered.size()];
                this.accounted = new boolean[ordered.size()];
                int index = 0;
                for (Map.Entry<Integer, FrozenDeclarations.Entry> entry : ordered.entrySet()) {
                    this.positions[index] = entry.getKey();
                    this.entries[index] = entry.getValue();
                    this.accounted[index] = accountsNow(index);
                    index++;
                }
            }
        }

        private boolean accountsNow(int index) {
            FrozenDeclarations.Seat seat = entries[index].seat();
            return log.seatStored(seat.worldId(), seat.domainId(), seat.planSequence(),
                seat.position())
                || hasLiveTicket(seat)
                || seatDisposed(declarations, entries[index]);
        }

        private boolean hasLiveTicket(FrozenDeclarations.Seat seat) {
            if (tickets.isEmpty()) {
                return false;
            }
            for (CommitTicket ticket : tickets.values()) {
                if (ticket.planSequence() == seat.planSequence()
                    && ticket.position() == seat.position()
                    && ticket.batch().worldId().equals(seat.worldId())
                    && ticket.batch().domainId().equals(seat.domainId())) {
                    return true;
                }
            }
            return false;
        }

        private void account(int position) {
            int hint = accountHint;
            if (hint < positions.length && positions[hint] == position) {
                accounted[hint] = true;
                accountHint = hint + 1;
                return;
            }
            int index = java.util.Arrays.binarySearch(positions, position);
            if (index >= 0) {
                accounted[index] = true;
                accountHint = index + 1;
            }
        }

        private void unaccount(int position) {
            int index = java.util.Arrays.binarySearch(positions, position);
            if (index >= 0) {
                accounted[index] = false;
                // A seat given back may sit behind the scan point again: a later place must still
                // see it as pending, not as a seat this begin already accounted for.
                cursor = Math.min(cursor, index);
                accountHint = Math.min(accountHint, index);
            }
        }

        private boolean hasPendingBefore(int position) {
            while (cursor < positions.length && positions[cursor] < position) {
                if (!accounted[cursor]) {
                    if (accountsNow(cursor)) {
                        accounted[cursor] = true;
                    } else {
                        return true;
                    }
                }
                cursor++;
            }
            return false;
        }
    }

    /** Whether the world generation or the grant the line was frozen under has moved since. A plain
     * line declares neither, so nothing of it can drift. The current validity of the grant is its
     * own criterion: it is the live slot read here, against the number the line ORIGINALLY froze,
     * and it is never answered from this plan's own record - a record whose slot moved on without a
     * new grant still carries the old number, so a record read here could not see the drift at all.
     * The answer taken at the reservation is never reused as this check either. */
    private boolean frozenValuesMoved(CommitTicket ticket) {
        CommitLog.Identity identity = ticket.identity();
        if (identity.schemaVersion() != CommitLog.SCHEMA_TYPED) {
            return false;
        }
        IdentityWitness.Source source = log.identitySource();
        if (source == null) {
            return true;
        }
        if (source.liveWorldEpoch(ticket.batch().worldId()) != identity.worldEpoch()) {
            return true;
        }
        IdentityWitness.Authorization authorization = source.liveAuthorization(
            ticket.planSequence(), ticket.controller(), ticket.batch().worldId(),
            ticket.batch().domainId(), ticket.batch().nodeKey());
        // A record that is no longer this plan's own refuses the start as well: the number the line
        // holds cannot be confirmed against a source that answers nothing.
        return !authorization.refusal().isEmpty() || !authorization.validity().carries()
            || authorization.validity().generation() != identity.authorizationGeneration();
    }

    /** Gives back a begun ticket that provably never entered its effect: the dispatch refused it
     * before any body ran and no shared access was taken. Only the caller that owns the dispatch
     * decision may use this; an uncertain start keeps its PUBLISHING obligation instead. */
    public ReleaseResult abandonUnstarted(CommitTicket ticket, String diagnostic) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return new ReleaseResult(false, "off-owner-thread");
        }
        if (ticket == null || tickets.get(ticket.ticketId()) != ticket) {
            unknownTicket++;
            return new ReleaseResult(false, "unknown-ticket");
        }
        if (ticket.logLifetime() != log.logLifetime()
            || ticket.controller().lifetime() != controller.lifetime()
            || ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            return new ReleaseResult(false, "stale-ticket");
        }
        if (phases.get(ticket.ticketId()) != Phase.PUBLISHING) {
            requestRefusals++;
            return new ReleaseResult(false, "not-publishing");
        }
        giveBack(ticket);
        released++;
        append(new TerminalEntry(ticket.ticketId(), ticket.identity().effectRef(), "RELEASED",
            ticket.planSequence(), ticket.position(), 0, 0,
            "abandon-unstarted" + (diagnostic == null || diagnostic.isEmpty() ? "" : "|" + diagnostic)));
        return new ReleaseResult(true, "abandoned-unstarted");
    }

    /** Writes the terminal line of a publishing ticket from the reservations it holds. */
    public FinalizeResult finalize(CommitTicket ticket, CommitTicket.Outcome outcome) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return refused(RejectCode.COUNTER_MISSING, "off-owner-thread", null);
        }
        if (ticket == null || outcome == null) {
            unknownTicket++;
            return refused(RejectCode.COUNTER_MISSING, "unknown-ticket", null);
        }
        if (finished.contains(ticket.ticketId())) {
            doubleFinalize++;
            return refused(RejectCode.COUNTER_MISSING, "already-finalized", outcome.terminal());
        }
        if (tickets.get(ticket.ticketId()) != ticket) {
            unknownTicket++;
            return refused(RejectCode.COUNTER_MISSING, "unknown-ticket", outcome.terminal());
        }
        if (ticket.logLifetime() != log.logLifetime() || ticket.effectSlot().storeId() != store.storeId()
            || ticket.controller().lifetime() != controller.lifetime()) {
            crossLogRefusals++;
            return refused(RejectCode.COUNTER_MISSING, "cross-log-handle", outcome.terminal());
        }
        if (ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            if (phases.get(ticket.ticketId()) == Phase.PUBLISHING) {
                // Its side effect has run and this lifecycle can no longer write its line: the item is
                // carried as one waiting for a disposition, not as a publish still in flight.
                phases.put(ticket.ticketId(), Phase.UNRECORDED);
                pend(ticket, RejectCode.COUNTER_MISSING, "stale-ticket");
            }
            return refused(RejectCode.COUNTER_MISSING, "stale-ticket", outcome.terminal());
        }
        if (phases.get(ticket.ticketId()) == Phase.FINISHED) {
            doubleFinalize++;
            return refused(RejectCode.COUNTER_MISSING, "already-finalized", outcome.terminal());
        }
        Phase phase = phases.get(ticket.ticketId());
        if (phase != Phase.PUBLISHING && phase != Phase.UNRECORDED) {
            requestRefusals++;
            return refused(RejectCode.COMMIT_ORDER_VIOLATION, "not-publishing", outcome.terminal());
        }
        String malformed = malformedOutcome(outcome, ticket);
        if (malformed != null) {
            // A terminal that cannot be read is not a terminal. The item stops reading as a publish and
            // is carried as one whose line is not written, with the reason it is waiting on.
            phases.put(ticket.ticketId(), Phase.UNRECORDED);
            pend(ticket, RejectCode.VERSION_MISMATCH, malformed);
            return refused(RejectCode.VERSION_MISMATCH, malformed, outcome.terminal());
        }
        CommitLog.Verdict verdict;
        try {
            verdict = log.recordTicket(ticket, outcome);
        } catch (RuntimeException | Error thrown) {
            phases.put(ticket.ticketId(), Phase.UNRECORDED);
            pend(ticket, RejectCode.COUNTER_MISSING, "record-threw");
            return refused(RejectCode.COUNTER_MISSING, "record-threw", outcome.terminal());
        }
        if (!verdict.logged()) {
            // The side effect has run and the line is not written. The ticket leaves the publishing
            // state for the one that says so and is readable as an item still waiting for its line;
            // a later call may still write it, and the counters say how often it was tried.
            RejectCode refusedCode = verdict.code() == null ? RejectCode.COUNTER_MISSING : verdict.code();
            phases.put(ticket.ticketId(), Phase.UNRECORDED);
            pend(ticket, refusedCode, "record-refused");
            return refused(refusedCode, "record-refused", outcome.terminal());
        }
        phases.remove(ticket.ticketId());
        tickets.remove(ticket.ticketId());
        pendings.remove(ticket.ticketId());
        remember(ticket.ticketId());
        handOver(ticket.ticketId());
        finalized++;
        if (UpdateIdentityTrace.on()) {
            UpdateIdentityTrace.line("terminal", "", "ticket=" + ticket.ticketId(),
                "terminal=" + outcome.terminal(), "unit=" + outcome.unitCount());
        }
        int successBatch = outcome.terminal() == CommitTicket.Terminal.PUBLISHED ? 1 : 0;
        switch (outcome.terminal()) {
            case PUBLISHED -> {
                publishedTotal++;
                unitTotal += outcome.unitCount();
            }
            case PARTIAL -> {
                partialTotal++;
                partialUnits += outcome.unitCount();
            }
            case FAILED -> {
                failedTotal++;
                failedUnits += outcome.unitCount();
            }
        }
        append(new TerminalEntry(ticket.ticketId(), ticket.identity().effectRef(),
            outcome.terminal().name(), ticket.planSequence(), ticket.position(),
            outcome.unitCount(), successBatch, outcome.note()));
        if (versionSource != null && outcome.terminal() == CommitTicket.Terminal.PUBLISHED) {
            // The line is stored: the pair's state revision moves once, so a later fragment of the
            // same wave is built against the number this publication left behind. A partial or
            // failed terminal stores no state, and a terminal the log refused never reaches here.
            versionSource.advance(ticket.batch().worldId(), ticket.batch().domainId());
        }
        return new FinalizeResult(true, null, "recorded", outcome.terminal(), successBatch,
            outcome.unitCount());
    }

    /** Settles one ticket whose side effect may have run and whose terminal line is not written: one
     * fault line is stored with the fault code and the identity of the ticket, and only after that
     * line is stored are its effect room and its place given back. A ticket that is not waiting, is
     * stale against this lifecycle, or whose effect is still publishing is refused and keeps its
     * room; a settled ticket leaves its obligation in the bounded fault ledger. */
    public FaultResult settleFault(CommitTicket ticket, RejectCode code) {
        return settleFault(ticket, code, "");
    }

    /** The same settlement with a diagnostic kept in the fault ledger. The fault line carries the
     * code; the diagnostic is the holder's own note and is never a line column. */
    public FaultResult settleFault(CommitTicket ticket, RejectCode code, String diagnostic) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return faultRefused(RejectCode.COUNTER_MISSING, "off-owner-thread", ticket);
        }
        if (ticket == null) {
            unknownTicket++;
            return faultRefused(RejectCode.COUNTER_MISSING, "unknown-ticket", null);
        }
        if (tickets.get(ticket.ticketId()) != ticket) {
            if (finished.contains(ticket.ticketId())) {
                doubleFinalize++;
                return faultRefused(RejectCode.COUNTER_MISSING, "already-finalized", ticket);
            }
            unknownTicket++;
            return faultRefused(RejectCode.COUNTER_MISSING, "unknown-ticket", ticket);
        }
        if (ticket.logLifetime() != log.logLifetime() || ticket.effectSlot().storeId() != store.storeId()
            || ticket.controller().lifetime() != controller.lifetime()) {
            crossLogRefusals++;
            return faultRefused(RejectCode.COUNTER_MISSING, "cross-log-handle", ticket);
        }
        if (ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            return faultRefused(RejectCode.COUNTER_MISSING, "stale-ticket", ticket);
        }
        Phase phase = phases.get(ticket.ticketId());
        if (phase == Phase.PUBLISHING) {
            // The side effect is still running: the same safe point that gates a reset gates this
            // record, so the fault waits instead of writing over a publish that has not ended.
            faultDeferred++;
            return faultRefused(RejectCode.QUEUE_CAP_EXCEEDED, "publishing", ticket);
        }
        if (phase != Phase.UNRECORDED) {
            requestRefusals++;
            return faultRefused(RejectCode.COMMIT_ORDER_VIOLATION, "not-unrecorded", ticket);
        }
        if (code == null) {
            requestRefusals++;
            return faultRefused(RejectCode.COUNTER_MISSING, "fault-code-missing", ticket);
        }
        if (publishing() > 0) {
            faultDeferred++;
            return faultRefused(RejectCode.QUEUE_CAP_EXCEEDED, "publishing-in-flight", ticket);
        }
        Pending pending = pendings.get(ticket.ticketId());
        if (pending == null) {
            unknownTicket++;
            return faultRefused(RejectCode.COUNTER_MISSING, "unknown-ticket", ticket);
        }
        CommitLog.Verdict verdict;
        try {
            verdict = log.recordFault(ticket, code);
        } catch (RuntimeException | Error thrown) {
            return faultRefused(RejectCode.COUNTER_MISSING, "fault-record-threw", ticket);
        }
        if (!verdict.logged()) {
            RejectCode refusedCode = verdict.code() == null ? RejectCode.COUNTER_MISSING
                : verdict.code();
            return faultRefused(refusedCode, "fault-record-refused", ticket);
        }
        // The fault line is stored first: only now does the room go back, and the obligation the
        // ticket could not discharge stays readable in the fault ledger rather than with the room.
        boolean released = store.releaseCapacity(ticket.effectSlot());
        phases.remove(ticket.ticketId());
        tickets.remove(ticket.ticketId());
        pendings.remove(ticket.ticketId());
        handOver(ticket.ticketId());
        remember(ticket.ticketId());
        finalized++;
        faultSettled++;
        append(new TerminalEntry(ticket.ticketId(), ticket.identity().effectRef(), "FAULT",
            ticket.planSequence(), ticket.position(), 0, 0,
            code.name() + (diagnostic == null || diagnostic.isEmpty() ? "" : "|" + diagnostic)));
        recall(new Fault(ticket.ticketId(), ticket.identity().effectRef(), ticket.planSequence(),
            ticket.position(), code, pending.diagnostic(), pending.attempts()));
        return new FaultResult(true, null, released ? "fault-recorded" : "fault-recorded-room-kept",
            ticket.ticketId(), ticket.identity().effectRef());
    }

    /** Gives a reservation back without a line. Only a ticket that never published can go back. */
    public ReleaseResult release(CommitTicket ticket, CommitTicket.ReleaseReason reason) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return new ReleaseResult(false, "off-owner-thread");
        }
        if (ticket == null || tickets.get(ticket.ticketId()) != ticket) {
            unknownTicket++;
            return new ReleaseResult(false, "unknown-ticket");
        }
        if (ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            return new ReleaseResult(false, "stale-ticket");
        }
        Phase phase = phases.get(ticket.ticketId());
        if (phase == Phase.FINISHED) {
            doubleFinalize++;
            return new ReleaseResult(false, "already-finalized");
        }
        if (phase != Phase.RESERVED) {
            requestRefusals++;
            return new ReleaseResult(false, phase == Phase.UNRECORDED ? "unrecorded" : "publishing");
        }
        giveBack(ticket);
        released++;
        append(new TerminalEntry(ticket.ticketId(), ticket.identity().effectRef(),
            "RELEASED", ticket.planSequence(), ticket.position(), 0, 0,
            reason == null ? "" : reason.name()));
        return new ReleaseResult(true, "released");
    }

    /** Asks the frozen plan again for a ticket that has not published. A plan that no longer gives
     * this line its place is not a reason to move the line: the reservation is given back. */
    public ReleaseResult revalidate(CommitTicket ticket) {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return new ReleaseResult(false, "off-owner-thread");
        }
        if (ticket == null || tickets.get(ticket.ticketId()) != ticket
            || phases.get(ticket.ticketId()) != Phase.RESERVED) {
            return new ReleaseResult(false, "not-reserved");
        }
        CommitLog.Resolved resolved = plans == null ? null
            : plans.resolve(ticket.batch().worldId(), ticket.batch().domainId(), ticket.batch().nodeKey());
        if (resolved != null && resolved.planSequence() == ticket.planSequence()
            && resolved.position() == ticket.position()) {
            return new ReleaseResult(false, "still-planned");
        }
        ReleaseResult gone = release(ticket, CommitTicket.ReleaseReason.PLAN_REBUILT);
        return new ReleaseResult(gone.released(), gone.released() ? "plan-rebuilt" : gone.diagnostic());
    }

    private void giveBack(CommitTicket ticket) {
        store.releaseCapacity(ticket.effectSlot());
        log.releaseSlot(ticket.ringSlot());
        unaccountSeat(ticket.batch().worldId(), ticket.batch().domainId(), ticket.planSequence(),
            ticket.position());
        phases.remove(ticket.ticketId());
        tickets.remove(ticket.ticketId());
        pendings.remove(ticket.ticketId());
        // A reservation that wrote no line owes no freeze: the obligation ends with the ticket.
        settle(ticket.ticketId());
    }

    /** Gives the obligation of one ticket to the log once its terminal line is stored: from there the
     * unread line is what keeps the freeze readable, and the log settles it when it reads it. */
    private void handOver(long ticketId) {
        IdentityWitness.Obligation held = obligations.remove(ticketId);
        if (held != null) {
            log.holdUnread(held);
        }
    }

    private void settle(long ticketId) {
        IdentityWitness.Obligation held = obligations.remove(ticketId);
        if (held != null) {
            held.settle();
        }
    }

    private void pend(CommitTicket ticket, RejectCode code, String diagnostic) {
        Pending held = pendings.get(ticket.ticketId());
        pendings.put(ticket.ticketId(), new Pending(ticket.ticketId(), ticket.identity().effectRef(),
            ticket.planSequence(), ticket.position(), code, diagnostic,
            held == null ? 1 : held.attempts() + 1, held == null ? log.tickIndex() : held.sinceTick()));
    }

    /** Why a terminal cannot be read as one, or null when it can. A unit count is a number of
     * published things: a negative one is not a count, and a terminal without a state or without an
     * operation names nothing to record. Whether the payload fits the promise the reservation made is
     * judged by the store, which faults and stops handing out room when it does not. */
    private static String malformedOutcome(CommitTicket.Outcome outcome, CommitTicket ticket) {
        if (outcome.terminal() == null) {
            return "terminal-undeclared";
        }
        if (outcome.unitCount() < 0) {
            return "unit-count-negative";
        }
        if (outcome.operationKind().isEmpty()) {
            return "operation-undeclared";
        }
        if (outcome.rows().size() != ticket.batch().rows()) {
            return "row-count-mismatch";
        }
        return null;
    }

    private void remember(long ticketId) {
        finished.add(ticketId);
        while (finished.size() > LEDGER_LIMIT) {
            finished.removeFirstLong();
        }
    }

    /** Keeps one settled fault readable inside the same bound as the terminal ledger. */
    private void recall(Fault fault) {
        faults.addLast(fault);
        while (faults.size() > LEDGER_LIMIT) {
            faults.removeFirst();
            faultEvicted++;
        }
    }

    private FinalizeResult refused(RejectCode code, String diagnostic, CommitTicket.Terminal terminal) {
        return new FinalizeResult(false, code, diagnostic, terminal, 0, 0L);
    }

    private FaultResult faultRefused(RejectCode code, String diagnostic, CommitTicket ticket) {
        return new FaultResult(false, code, diagnostic, ticket == null ? 0L : ticket.ticketId(),
            ticket == null ? 0L : ticket.identity().effectRef());
    }

    private void append(TerminalEntry entry) {
        ledger.addLast(entry);
        while (ledger.size() > LEDGER_LIMIT) {
            ledger.removeFirst();
            ledgerEvicted++;
        }
    }

    /** Ends the lifecycle: a reservation that never published is given back, a line that is
     * publishing is left alone, and the caller is told how many of each there were. */
    public ResetResult onReset() {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return new ResetResult(0, publishing());
        }
        int voided = giveBackUnpublished("VOIDED", "reset");
        seatPrefixes.clear();
        lastPrefixWorld = null;
        lastPrefixDomain = null;
        lastPrefix = null;
        finished.clear();
        int publishing = publishing();
        resetDuringPublish += publishing;
        return new ResetResult(voided, publishing);
    }

    /** Stops this holder from taking anything new and gives back every reservation that never
     * published. A reset ends one generation and keeps the holder; a close ends the holder, and the
     * items whose side effect has run keep their room, their slot and their entry: a line that may
     * have been published by the host is not thrown away with the table it was waiting in. */
    public CloseResult close() {
        if (Thread.currentThread() != ownerThread) {
            offThreadRefusals++;
            return new CloseResult(0, pendings.size(), publishing());
        }
        closed = true;
        int givenBack = giveBackUnpublished("CLOSED", "close");
        seatPrefixes.clear();
        lastPrefixWorld = null;
        lastPrefixDomain = null;
        lastPrefix = null;
        finished.clear();
        return new CloseResult(givenBack, pendings.size(), publishing());
    }

    /** Gives back every reservation of this holder that never published and writes one terminal
     * entry for each. What it gave back is counted as released: the balance of the lifecycle closes
     * over a reset and over a close alike. */
    private int giveBackUnpublished(String state, String note) {
        List<Long> voided = new ArrayList<>();
        for (Map.Entry<Long, Phase> entry : phases.entrySet()) {
            if (entry.getValue() == Phase.RESERVED) {
                voided.add(entry.getKey());
            }
        }
        for (Long id : voided) {
            CommitTicket ticket = tickets.get(id);
            if (ticket == null) {
                continue;
            }
            giveBack(ticket);
            released++;
            resetVoided++;
            append(new TerminalEntry(id, ticket.identity().effectRef(), state, ticket.planSequence(),
                ticket.position(), 0, 0, note));
        }
        return voided.size();
    }

    /** The reservations still in flight, by the state they are in. */
    public int outstanding() {
        return tickets.size();
    }

    /** The lines whose side effect is running right now. An item whose record was refused is not
     * one of them: it waits for a disposition and is read through {@link #pendingDispositions()}. */
    public int publishing() {
        int count = 0;
        for (Phase phase : phases.values()) {
            if (phase == Phase.PUBLISHING) {
                count++;
            }
        }
        return count;
    }

    /** The items whose side effect has run and whose terminal line is not written, newest last. */
    public List<Pending> pendingDispositions() {
        return List.copyOf(pendings.values());
    }

    public int pendingCount() {
        return pendings.size();
    }

    /** The oldest item still waiting for a terminal line, or null when nothing waits. Internal
     * reading: it is not published as a read key. */
    public Pending oldestPending() {
        for (Pending pending : pendings.values()) {
            return pending;
        }
        return null;
    }

    /** How many log ticks the oldest pending obligation has waited: zero when nothing waits. The
     * holder reads the log's own tick column; no read key is added. */
    public long oldestPendingAge() {
        Pending oldest = oldestPending();
        return oldest == null ? 0L : Math.max(0L, log.tickIndex() - oldest.sinceTick());
    }

    /** The ticket one item is carried under, or null once it has ended. A disposed item leaves
     * nothing behind, so the identity a caller held is only good while the item waits. */
    public CommitTicket ticket(long ticketId) {
        return tickets.get(ticketId);
    }

    /** The entries this holder keeps for the reservations in flight: an ended ticket leaves none
     * behind, so the table cannot grow with the number of lines a lifecycle took. */
    public int stateEntries() {
        return tickets.size() + phases.size() + pendings.size();
    }

    /** The ids of the tickets that ended recently, kept only to answer a repeated terminal. */
    public int finishedEntries() {
        return finished.size();
    }

    /** Whether this holder takes nothing new. */
    public boolean closed() {
        return closed;
    }

    /** Whether every reservation ever taken is finalized, given back, or still in flight. */
    public boolean conservationHolds() {
        return reserveSuccess == finalized + released + outstanding();
    }

    public List<TerminalEntry> terminalLedger() {
        return List.copyOf(ledger);
    }

    /** The settled faults this holder still keeps, oldest first, at most the ledger bound. */
    public List<Fault> faultLedger() {
        return List.copyOf(faults);
    }

    /** The settled faults this holder still keeps in the bounded ledger. */
    public int faultCount() {
        return faults.size();
    }

    /** How many tickets this holder settled with a fault line. */
    public long faultSettled() {
        return faultSettled;
    }

    /** How often a fault waited because a side effect of this holder was still publishing. */
    public long faultDeferred() {
        return faultDeferred;
    }

    /** How many settled faults left the bounded ledger at its cap. */
    public long faultEvicted() {
        return faultEvicted;
    }

    public long reserveSuccess() {
        return reserveSuccess;
    }

    public long finalized() {
        return finalized;
    }

    public long releasedCount() {
        return released;
    }

    public long publishedTotal() {
        return publishedTotal;
    }

    public long partialTotal() {
        return partialTotal;
    }

    public long failedTotal() {
        return failedTotal;
    }

    /** The physical units the published lines reported. It is never read out of the rows of a
     * record or the field names it declares, and a terminal that did not publish counts here not at
     * all: those units are read through {@link #partialUnits()} and {@link #failedUnits()}. */
    public long unitTotal() {
        return unitTotal;
    }

    /** The units the partial terminals reported, kept apart from the published ones. */
    public long partialUnits() {
        return partialUnits;
    }

    /** The units the failed terminals reported, kept apart from the published ones. */
    public long failedUnits() {
        return failedUnits;
    }

    public long doubleFinalize() {
        return doubleFinalize;
    }

    public long unknownTicket() {
        return unknownTicket;
    }

    public long crossLogRefusals() {
        return crossLogRefusals;
    }

    public long staleRefusals() {
        return staleRefusals;
    }

    public long offThreadRefusals() {
        return offThreadRefusals;
    }

    public long requestRefusals() {
        return requestRefusals;
    }

    public long reservationRefusals() {
        return reservationRefusals;
    }

    public long resetVoided() {
        return resetVoided;
    }

    public long resetDuringPublish() {
        return resetDuringPublish;
    }

    public long ledgerEvicted() {
        return ledgerEvicted;
    }

    /** The side effects that were not started because an earlier place of their pair had not ended. */
    public long publishRefusals() {
        return publishRefusals;
    }

    /** The reservations the sealed declarations refused before a ring slot or a room was taken. */
    public long witnessRefusals() {
        return witnessRefusals;
    }

    /** The starts refused because the live world generation or grant no longer matched the frozen
     * one. */
    public long driftRefusals() {
        return driftRefusals;
    }
}
