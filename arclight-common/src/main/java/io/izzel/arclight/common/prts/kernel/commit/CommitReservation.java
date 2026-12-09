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
    /** Per-ticket state kept in one non-shrinking open-addressing map to avoid 3x probes and
     * per-tick grow/shrink rehashing at 4k-8k concurrent tickets. */
    private static final class TicketSlot {
        final CommitTicket ticket;
        Phase phase;
        IdentityWitness.Obligation obligation;

        TicketSlot(CommitTicket ticket, Phase phase, IdentityWitness.Obligation obligation) {
            this.ticket = ticket;
            this.phase = phase;
            this.obligation = obligation;
        }
    }

    private final MonotonicLongMaps.ObjMap<TicketSlot> ticketSlots =
        new MonotonicLongMaps.ObjMap<>();
    /** The held seat of each ticket, indexed so a place-held query does not scan every ticket in
     * the process-wide holder. A scale tick holds thousands of them at once. */
    /** One prefix cursor per plan: the earlier seats each begin already accounts for, read once
     * instead of walking the whole declaration table for every row. */
    private final Map<String, SeatPrefix> seatPrefixes = new HashMap<>();
    private String lastPrefixWorld;
    private String lastPrefixDomain;
    private SeatPrefix lastPrefix;
    private int[] scratchPositions = new int[512];
    private long[] scratchRefs = new long[512];
    private int[] scratchMaxRecs = new int[512];
    private int[] scratchMaxBytes = new int[512];
    private TicketSlot[] scratchTicketSlots = new TicketSlot[512];
    private TicketSlot[] scratchMatchedSlots = new TicketSlot[1024];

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

        /** Moves the pair's state revision by {@code count} published lines. */
        default long advanceBy(String worldId, String domainId, int count) {
            long last = io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED;
            for (int i = 0; i < count; i++) {
                last = advance(worldId, domainId);
            }
            return last;
        }
    }
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Pending> pendings =
        new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    private final Deque<TerminalEntry> ledger = new ArrayDeque<>();
    private final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet finished =
        new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet(LEDGER_LIMIT + 8);
    private long maxFinishedTicketId = Long.MIN_VALUE;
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

    /** Bounded per-domain disposition table keeping at most the latest two plan sequences so old
     * ticks never leak or disable fast uniform batch admission for subsequent plans. */
    private static final class DomainDispositions {
        long epoch = Long.MIN_VALUE;
        String lifecycleKey = "";
        long currentPlan = Long.MIN_VALUE;
        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<SeatDisposition> current;
        long prevPlan = Long.MIN_VALUE;
        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<SeatDisposition> prev;

        void resetIfStale(String key, long resetEpoch) {
            if (epoch != resetEpoch || !lifecycleKey.equals(key)) {
                lifecycleKey = key;
                epoch = resetEpoch;
                currentPlan = Long.MIN_VALUE;
                current = null;
                prevPlan = Long.MIN_VALUE;
                prev = null;
            }
        }

        SeatDisposition get(long planSeq, int pos) {
            if (planSeq == currentPlan && current != null) {
                return current.get(pos);
            }
            if (planSeq == prevPlan && prev != null) {
                return prev.get(pos);
            }
            return null;
        }

        boolean hasForPlan(long planSeq) {
            return (planSeq == currentPlan && current != null && !current.isEmpty())
                || (planSeq == prevPlan && prev != null && !prev.isEmpty());
        }

        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<SeatDisposition> mapForPlan(long planSeq) {
            if (planSeq == currentPlan && current != null && !current.isEmpty()) {
                return current;
            }
            if (planSeq == prevPlan && prev != null && !prev.isEmpty()) {
                return prev;
            }
            return null;
        }

        void put(long planSeq, int pos, SeatDisposition disp) {
            if (planSeq == currentPlan && current != null) {
                current.put(pos, disp);
                return;
            }
            if (planSeq == prevPlan && prev != null) {
                prev.put(pos, disp);
                return;
            }
            if (current != null) {
                prevPlan = currentPlan;
                prev = current;
            }
            currentPlan = planSeq;
            current = new it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<>(16);
            current.put(pos, disp);
        }
    }

    public record DispositionResult(boolean disposed, boolean duplicate, String diagnostic) {

        static DispositionResult refused(String diagnostic) {
            return new DispositionResult(false, false, diagnostic);
        }
    }

    private long consumedPublished;

    private final java.util.Map<String, DomainDispositions> seatDispositions = new HashMap<>(8);
    private long seatsDisposed;
    private long dispositionRefusals;

    private static String domainDispKey(String worldId, String domainId) {
        return worldId + '\0' + domainId;
    }

    private boolean hasDisposedForPlan(String worldId, String domainId, long planSeq) {
        if (seatDispositions.isEmpty()) {
            return false;
        }
        DomainDispositions bucket = seatDispositions.get(domainDispKey(worldId, domainId));
        if (bucket == null) {
            return false;
        }
        if (bucket.epoch != epochs.current() || !bucket.lifecycleKey.equals(controller().lifecycleKey())) {
            return false;
        }
        return bucket.hasForPlan(planSeq);
    }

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
        for (TicketSlot slot : ticketSlots.values()) {
            CommitTicket ticket = slot.ticket;
            if (ticket.planSequence() != planSequence || ticket.position() != position
                || !ticket.batch().worldId().equals(worldId)
                || !ticket.batch().domainId().equals(domainId)) {
                continue;
            }
            if (slot.phase != Phase.FINISHED) {
                dispositionRefusals++;
                return DispositionResult.refused("ticket-in-flight");
            }
        }
        String lKey = controller().lifecycleKey();
        long curEpoch = epochs.current();
        DomainDispositions bucket = seatDispositions.computeIfAbsent(
            domainDispKey(worldId, domainId), k -> new DomainDispositions());
        bucket.resetIfStale(lKey, curEpoch);
        SeatDisposition held = bucket.get(planSequence, position);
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
        bucket.put(planSequence, position, new SeatDisposition(worldId, domainId, planSequence, position,
            entry.nodeKey(), entry.instanceId(), entry.worldEpoch(),
            declarations.freeze().lifecycleKey(), declarations.freeze().generation(), cause));
        accountSeat(declarations, worldId, domainId, planSequence, position);
        seatsDisposed++;
        return new DispositionResult(true, false, "disposed");
    }

    /** Whether this exact seat of this exact freeze already has a native no-effect terminal. */
    public boolean seatDisposed(FrozenDeclarations declarations, FrozenDeclarations.Entry entry) {
        if (seatDispositions.isEmpty() || declarations == null || entry == null || entry.seat() == null) {
            return false;
        }
        FrozenDeclarations.Seat seat = entry.seat();
        DomainDispositions bucket = seatDispositions.get(domainDispKey(seat.worldId(), seat.domainId()));
        if (bucket == null || bucket.epoch != epochs.current()
            || !bucket.lifecycleKey.equals(controller().lifecycleKey())) {
            return false;
        }
        SeatDisposition held = bucket.get(seat.planSequence(), seat.position());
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
        if (!ticketSlots.isEmpty()) {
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
    public boolean[] consumePublishedBatch(List<CommitTicket> batch) {
        int count = batch.size();
        boolean[] answers = new boolean[count];
        if (!ownsThread()) {
            offThreadRefusals += count;
            return answers;
        }
        long[] refs = new long[count];
        int[] indices = new int[count];
        int valid = 0;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batch.get(i);
            if (ticket != null && ticket.identity() != null) {
                refs[valid] = ticket.identity().effectRef();
                indices[valid] = i;
                valid++;
            }
        }
        if (valid == 0) {
            return answers;
        }
        boolean[] storeResults = store.consumeBatch(refs, valid);
        for (int j = 0; j < valid; j++) {
            if (storeResults[j]) {
                answers[indices[j]] = true;
                consumedPublished++;
            }
        }
        return answers;
    }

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

    /** Fused uniform-batch validation, slot & capacity reservation, and publish start writing
     * directly into {@code outTickets[0..count-1]} with zero intermediate run/result wrappers.
     * Leaves all state unchanged and returns false on any edge case so callers fall back to the
     * per-row {@link #inspect} + {@link SeatRun#admit} path. */
    boolean tryReserveAndBeginPublishUniform(List<CommitTicket.ReserveRequest> requests,
                                             CommitTicket[] outTickets) {
        int count = requests.size();
        if (count <= 1 || outTickets == null || outTickets.length < count
            || Thread.currentThread() != ownerThread || closed
            || store.halted()) {
            return false;
        }
        IdentityWitness.Source source = log.identitySource();
        if (source == null || source.hasAnyRange()) {
            return false;
        }
        CommitTicket.ReserveRequest first = requests.get(0);
        if (first == null || !first.prepared() || first.identity() == null
            || first.worldId() == null || first.domainId() == null
            || first.worldId().isEmpty() || first.domainId().isEmpty()
            || first.nodeKey() == null || first.nodeKey().isEmpty() || first.kind() == null) {
            return false;
        }
        DomainDispositions dd = seatDispositions.isEmpty() ? null
            : seatDispositions.get(domainDispKey(first.worldId(), first.domainId()));
        it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<SeatDisposition> disposedMap = null;
        if (dd != null) {
            dd.resetIfStale(controller.lifecycleKey(), epochs.current());
            it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap<SeatDisposition> candidate =
                dd.mapForPlan(first.planSequence());
            if (candidate != null && !candidate.isEmpty()) {
                disposedMap = candidate;
            }
        }
        CommitNamespaces.Namespace liveCtrl = controller();
        CommitNamespaces.Namespace reqCtrl = first.controller();
        if (reqCtrl == null || !sameLifecycle(reqCtrl, liveCtrl)
            || liveCtrl.lifetime() != controller.lifetime()
            || liveCtrl.resetEpoch() != epochs.current()) {
            return false;
        }
        String worldId = first.worldId();
        String domainId = first.domainId();
        long planSeq = first.planSequence();
        CommitLog.OrderSource.DomainLookup domainLookup = plans == null ? null
            : plans.latestDomainLookup(worldId, domainId);
        if (domainLookup == null) {
            return false;
        }
        CommitLog.BatchPairState pairState = log.batchPairState(worldId, domainId);
        long expectedRev = versionSource == null ? first.expectedVersion()
            : versionSource.revisionOf(worldId, domainId);
        if (versionSource != null
            && expectedRev == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED) {
            return false;
        }
        FrozenDeclarations declarations = source.declarations(worldId, domainId, planSeq);
        IdentityWitness.Authorization auth = source.liveAuthorization(
            planSeq, liveCtrl, worldId, domainId, first.nodeKey());
        if (!auth.admitted() || !auth.refusal().isEmpty() || !auth.validity().carries()) {
            return false;
        }
        long expectedAuthGen = auth.source().generation();
        if (expectedAuthGen == CommitLog.NO_AUTHORIZATION_GENERATION
            || auth.validity().generation() != expectedAuthGen) {
            return false;
        }
        int firstPos = first.position();
        if (!pairState.placeAscending(planSeq, firstPos) || pairState.placeSpent(planSeq, firstPos)) {
            return false;
        }
        long firstWorldEpoch = first.identity().worldEpoch();
        if (!CommitLog.liveWorldEpoch(firstWorldEpoch)
            || source.liveWorldEpoch(worldId) != firstWorldEpoch) {
            return false;
        }
        boolean checkHeld = pairState.hasHeldAtOrAfter(planSeq, firstPos);
        long maxRecordedInst = pairState.maxRecordedInstanceId();
        if (scratchPositions.length < count) {
            scratchPositions = new int[count];
            scratchRefs = new long[count];
            scratchMaxRecs = new int[count];
            scratchMaxBytes = new int[count];
        }
        int[] positions = scratchPositions;
        long[] refs = scratchRefs;
        int[] maxRecs = scratchMaxRecs;
        int[] maxBytes = scratchMaxBytes;
        CommitTicket.Covered lastCovered = null;
        EffectStore.Effect lastPub = null;
        int prevPos = firstPos - 1;
        boolean contiguous = true;
        boolean needPerRowLookup = false;
        for (int i = 0; i < count; i++) {
            CommitTicket.ReserveRequest req = requests.get(i);
            if (req == null || !req.prepared() || req.kind() == null
                || req.planSequence() != planSeq
                || (versionSource != null && req.expectedVersion() != expectedRev)
                || (req.worldId() != worldId && !worldId.equals(req.worldId()))
                || (req.domainId() != domainId && !domainId.equals(req.domainId()))
                || (req.controller() != reqCtrl && !reqCtrl.equals(req.controller()))) {
                return false;
            }
            int pos = req.position();
            if (pos <= prevPos || (disposedMap != null && disposedMap.containsKey(pos))) {
                return false;
            }
            if (pos != firstPos + i) {
                contiguous = false;
                needPerRowLookup = true;
            }
            prevPos = pos;
            if (needPerRowLookup) {
                String nodeKey = req.nodeKey();
                if (nodeKey == null || nodeKey.isEmpty()
                    || !domainLookup.matches(nodeKey, planSeq, pos)) {
                    return false;
                }
            }
            CommitLog.Identity id = req.identity();
            if (id == null || !id.declaredTyped()
                || id.schemaVersion() != CommitLog.SCHEMA_TYPED
                || id.worldEpoch() != firstWorldEpoch
                || id.authorizationGeneration() != expectedAuthGen
                || (id.instanceId() <= maxRecordedInst && pairState.instanceCollides(id))
                || (checkHeld && pairState.placeHeld(planSeq, pos))) {
                return false;
            }
            long expectedRef = id.effectRef();
            if (req.terminalsValidated()) {
                positions[i] = pos;
                refs[i] = expectedRef;
                maxRecs[i] = req.cachedMaxRecords();
                maxBytes[i] = req.cachedMaxBytes();
                continue;
            }
            int expectedRows = req.rows();
            EffectStore.Effect pub = req.published();
            EffectStore.Effect par = req.partial();
            EffectStore.Effect fail = req.failed();
            if (pub == null || pub.effectRef() != expectedRef
                || pub.normalizedRowCount() != expectedRows
                || par == null || par.effectRef() != expectedRef
                || par.normalizedRowCount() != expectedRows
                || fail == null || fail.effectRef() != expectedRef
                || fail.normalizedRowCount() != expectedRows) {
                return false;
            }
            CommitTicket.Covered cov;
            if (lastCovered != null && pub.rows() == lastPub.rows()
                && pub.operationKind().equals(lastPub.operationKind())
                && par.rows() == lastPub.rows()
                && fail.rows() == lastPub.rows()) {
                cov = lastCovered;
            } else {
                cov = covered(req);
                lastCovered = cov;
                lastPub = pub;
            }
            positions[i] = pos;
            refs[i] = expectedRef;
            maxRecs[i] = cov.maxRecords();
            maxBytes[i] = cov.maxBytes();
        }
        if (contiguous) {
            if (!domainLookup.matchesContiguous(requests, planSeq, firstPos, count)) {
                return false;
            }
        } else {
            for (int i = 0; i < count && positions[i] == firstPos + i; i++) {
                String nodeKey = requests.get(i).nodeKey();
                if (nodeKey == null || nodeKey.isEmpty()
                    || !domainLookup.matches(nodeKey, planSeq, positions[i])) {
                    return false;
                }
            }
        }
        SeatPrefix prefix = declarations == null ? null
            : seatPrefix(declarations, worldId, domainId, planSeq);
        if (prefix != null && contiguous && prefix.contiguousPositions
            && prefix.hasPendingBefore(firstPos)) {
            return false;
        }
        CommitLog.RingSlot[] bulk = log.reserveSlotsArray(worldId, domainId, planSeq, positions,
            count);
        if (bulk == null) {
            return false;
        }
        if (!log.placesRunnableAscending(worldId, domainId, planSeq, firstPos, count)) {
            for (int i = 0; i < count; i++) {
                log.releaseSlot(bulk[i]);
            }
            return false;
        }
        EffectStore.CapacitySlot[] capSlots = store.reserveCapacitySlotsArray(refs, maxRecs,
            maxBytes, count);
        if (capSlots == null) {
            for (int i = 0; i < count; i++) {
                log.releaseSlot(bulk[i]);
            }
            return false;
        }
        if (prefix != null) {
            if (contiguous && prefix.contiguousPositions) {
                prefix.accountContiguous(firstPos, count);
            } else {
                for (int i = 0; i < count; i++) {
                    prefix.account(positions[i]);
                }
                for (int i = 0; i < count; i++) {
                    if (prefix.hasPendingBefore(positions[i])) {
                        for (int u = 0; u < count; u++) {
                            prefix.unaccount(positions[u]);
                        }
                        for (int u = 0; u < count; u++) {
                            store.releaseCapacity(capSlots[u]);
                            log.releaseSlot(bulk[u]);
                        }
                        return false;
                    }
                }
            }
        }
        long logLife = log.logLifetime();
        long baseTid = ticketIds.getAndAdd(count);
        if (scratchTicketSlots.length < count) {
            scratchTicketSlots = new TicketSlot[count];
        }
        TicketSlot[] newSlots = scratchTicketSlots;
        for (int i = 0; i < count; i++) {
            CommitTicket.ReserveRequest req = requests.get(i);
            CommitLog.Batch batch = req.cachedBatch();
            if (batch == null) {
                batch = new CommitLog.Batch(req.worldId(), req.domainId(), req.nodeKey(),
                    req.kind(), req.expectedVersion(), req.writeSetDigest(), req.rows());
            }
            CommitTicket ticket = new CommitTicket(baseTid + i + 1L, logLife,
                batch, req.identity(), planSeq, positions[i], bulk[i], capSlots[i], liveCtrl);
            IdentityWitness.Obligation obligation = source.oblige(declarations);
            newSlots[i] = new TicketSlot(ticket, Phase.PUBLISHING, obligation);
            outTickets[i] = ticket;
        }
        ticketSlots.putContiguous(baseTid + 1L, newSlots, count);
        java.util.Arrays.fill(newSlots, 0, count, null);
        reserveSuccess += count;
        return true;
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
            return new SeatRun(requests, judgeds, decided, slots, null);
        }
        if (closed) {
            requestRefusals += count;
            for (int index = 0; index < count; index++) {
                decided[index] = new ReserveResult(false, RejectCode.QUEUE_CAP_EXCEEDED,
                    "lifecycle-closed", null);
            }
            return new SeatRun(requests, judgeds, decided, slots, null);
        }
        int[] valid = new int[count];
        int validCount = 0;
        CommitTicket.ReserveRequest headReq = count > 0 ? requests.get(0) : null;
        boolean hasDisposed = headReq != null && headReq.worldId() != null && headReq.domainId() != null
            ? hasDisposedForPlan(headReq.worldId(), headReq.domainId(), headReq.planSequence())
            : !seatDispositions.isEmpty();
        boolean batchHalted = store.halted();
        CommitNamespaces.Namespace batchCtrl = controller();
        boolean batchHasAnyRange = count > 1 && !batchHalted && log.identitySource().hasAnyRange();
        if (count > 1 && !batchHalted && !batchHasAnyRange && !hasDisposed) {
            SeatRun fast = tryInspectUniformBatch(requests, judgeds, decided, slots, batchCtrl);
            if (fast != null) {
                return fast;
            }
        }
        BatchValidationCache cache = count > 1 && !batchHalted && !batchHasAnyRange
            ? new BatchValidationCache(batchCtrl) : null;
        for (int index = 0; index < count; index++) {
            CommitTicket.ReserveRequest request = requests.get(index);
            Judged judged = cache != null ? validateCached(request, cache) : validate(request);
            if (judged.refusal() != null) {
                requestRefusals++;
                decided[index] = new ReserveResult(false, judged.refusal().code(),
                    judged.refusal().diagnostic(), null);
                continue;
            }
            CommitLog.BatchPairState pairState = cache != null ? cache.pairState : null;
            boolean ascending = pairState != null
                ? pairState.placeAscending(request.planSequence(), request.position())
                : log.placeAscending(request.worldId(), request.domainId(), request.planSequence(),
                    request.position());
            if (!ascending) {
                // The place the plan gave this line is one the pair has already passed: a reservation
                // for it could only end in a refusal, so none is taken.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-passed", null);
                continue;
            }
            boolean spent = pairState != null
                ? pairState.placeSpent(request.planSequence(), request.position())
                : log.placeSpent(request.worldId(), request.domainId(), request.planSequence(),
                    request.position());
            if (spent) {
                // A stored line owns its seat: a second request for the same place cannot run twice.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-spent", null);
                continue;
            }
            if (pairState == null
                && log.placeHeld(request.worldId(), request.domainId(), request.planSequence(),
                    request.position())) {
                // The seat is already handed to another reservation: running this effect would produce
                // a write the log cannot take, so the request is refused before anything moves.
                requestRefusals++;
                decided[index] = new ReserveResult(false, RejectCode.COMMIT_ORDER_VIOLATION,
                    "place-held", null);
                continue;
            }
            if (hasDisposed && judged.declarations() != null) {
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
            valid[validCount++] = index;
        }
        seatRun(requests, valid, validCount, slots);
        EffectStore.CapacityResult[] preReserved = null;
        if (validCount > 1 && validCount == count && slots[0] != null) {
            long[] refs = new long[count];
            int[] maxRecs = new int[count];
            int[] maxBytes = new int[count];
            boolean allSlots = true;
            CommitTicket.Covered lastCovered = null;
            EffectStore.Effect lastPub = null;
            for (int index = 0; index < count; index++) {
                if (slots[index] == null) {
                    allSlots = false;
                    break;
                }
                CommitTicket.ReserveRequest request = requests.get(index);
                CommitTicket.Covered cov;
                if (lastCovered != null && lastPub != null
                    && request.published().operationKind().equals(lastPub.operationKind())
                    && request.published().rows() == lastPub.rows()
                    && request.partial().rows() == lastPub.rows()
                    && request.failed().rows() == lastPub.rows()) {
                    cov = lastCovered;
                } else {
                    cov = covered(request);
                    lastCovered = cov;
                    lastPub = request.published();
                }
                refs[index] = request.identity().effectRef();
                maxRecs[index] = cov.maxRecords();
                maxBytes[index] = cov.maxBytes();
            }
            if (allSlots) {
                preReserved = store.reserveCapacityBatch(refs, maxRecs, maxBytes, count);
            }
        }
        return new SeatRun(requests, judgeds, decided, slots, preReserved, false, false);
    }

    /** Single-pass uniform-batch validation + seat & effect reservation. Mutates nothing and returns
     * null on any mismatch so the exact per-row inspection path handles refusals identically. */
    private SeatRun tryInspectUniformBatch(List<CommitTicket.ReserveRequest> requests,
                                           Judged[] judgeds, ReserveResult[] decided,
                                           CommitLog.RingSlot[] slots,
                                           CommitNamespaces.Namespace liveCtrl) {
        int count = requests.size();
        CommitTicket.ReserveRequest first = requests.get(0);
        if (first == null || !first.prepared() || first.identity() == null
            || first.worldId() == null || first.domainId() == null
            || first.worldId().isEmpty() || first.domainId().isEmpty()
            || first.nodeKey() == null || first.nodeKey().isEmpty() || first.kind() == null) {
            return null;
        }
        CommitNamespaces.Namespace reqCtrl = first.controller();
        if (reqCtrl == null || !sameLifecycle(reqCtrl, liveCtrl)) {
            return null;
        }
        String worldId = first.worldId();
        String domainId = first.domainId();
        long planSeq = first.planSequence();
        CommitLog.OrderSource.DomainLookup domainLookup = plans == null ? null
            : plans.latestDomainLookup(worldId, domainId);
        if (domainLookup == null) {
            return null;
        }
        CommitLog.BatchPairState pairState = log.batchPairState(worldId, domainId);
        long expectedRev = versionSource == null ? first.expectedVersion()
            : versionSource.revisionOf(worldId, domainId);
        if (versionSource != null
            && expectedRev == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED) {
            return null;
        }
        FrozenDeclarations declarations = log.identitySource().declarations(worldId, domainId, planSeq);
        IdentityWitness.Authorization auth = log.identitySource().liveAuthorization(
            planSeq, reqCtrl, worldId, domainId, first.nodeKey());
        if (!auth.admitted()) {
            return null;
        }
        long expectedAuthGen = auth.source().generation();
        if (expectedAuthGen == CommitLog.NO_AUTHORIZATION_GENERATION) {
            return null;
        }
        int firstPos = first.position();
        if (!pairState.placeAscending(planSeq, firstPos) || pairState.placeSpent(planSeq, firstPos)) {
            return null;
        }
        long firstWorldEpoch = first.identity().worldEpoch();
        if (!CommitLog.liveWorldEpoch(firstWorldEpoch)) {
            return null;
        }
        boolean checkHeld = pairState.hasHeldAtOrAfter(planSeq, firstPos);
        long maxRecordedInst = pairState.maxRecordedInstanceId();
        int[] positions = new int[count];
        long[] refs = new long[count];
        int[] maxRecs = new int[count];
        int[] maxBytes = new int[count];
        CommitTicket.Covered lastCovered = null;
        EffectStore.Effect lastPub = null;
        int prevPos = firstPos - 1;
        boolean contiguous = true;
        boolean needPerRowLookup = false;
        for (int i = 0; i < count; i++) {
            CommitTicket.ReserveRequest req = requests.get(i);
            if (req == null || !req.prepared() || req.kind() == null
                || req.planSequence() != planSeq
                || (versionSource != null && req.expectedVersion() != expectedRev)
                || (req.worldId() != worldId && !worldId.equals(req.worldId()))
                || (req.domainId() != domainId && !domainId.equals(req.domainId()))
                || (req.controller() != reqCtrl && !reqCtrl.equals(req.controller()))) {
                return null;
            }
            int pos = req.position();
            if (pos <= prevPos) {
                return null;
            }
            if (pos != firstPos + i) {
                contiguous = false;
                needPerRowLookup = true;
            }
            prevPos = pos;
            if (needPerRowLookup) {
                String nodeKey = req.nodeKey();
                if (nodeKey == null || nodeKey.isEmpty()
                    || !domainLookup.matches(nodeKey, planSeq, pos)) {
                    return null;
                }
            }
            CommitLog.Identity id = req.identity();
            if (id == null || !id.declaredTyped()
                || id.schemaVersion() != CommitLog.SCHEMA_TYPED
                || id.worldEpoch() != firstWorldEpoch
                || id.authorizationGeneration() != expectedAuthGen
                || (id.instanceId() <= maxRecordedInst && pairState.instanceCollides(id))
                || (checkHeld && pairState.placeHeld(planSeq, pos))) {
                return null;
            }
            long expectedRef = id.effectRef();
            if (req.terminalsValidated()) {
                positions[i] = pos;
                refs[i] = expectedRef;
                maxRecs[i] = req.cachedMaxRecords();
                maxBytes[i] = req.cachedMaxBytes();
                continue;
            }
            int expectedRows = req.rows();
            EffectStore.Effect pub = req.published();
            EffectStore.Effect par = req.partial();
            EffectStore.Effect fail = req.failed();
            if (pub == null || pub.effectRef() != expectedRef
                || pub.normalizedRowCount() != expectedRows
                || par == null || par.effectRef() != expectedRef
                || par.normalizedRowCount() != expectedRows
                || fail == null || fail.effectRef() != expectedRef
                || fail.normalizedRowCount() != expectedRows) {
                return null;
            }
            CommitTicket.Covered cov;
            if (lastCovered != null && lastPub != null
                && (pub.operationKind() == lastPub.operationKind()
                    || pub.operationKind().equals(lastPub.operationKind()))
                && pub.rows() == lastPub.rows()
                && par.rows() == lastPub.rows()
                && fail.rows() == lastPub.rows()) {
                cov = lastCovered;
            } else {
                cov = covered(req);
                lastCovered = cov;
                lastPub = pub;
            }
            positions[i] = pos;
            refs[i] = expectedRef;
            maxRecs[i] = cov.maxRecords();
            maxBytes[i] = cov.maxBytes();
        }
        if (contiguous) {
            if (!domainLookup.matchesContiguous(requests, planSeq, firstPos, count)) {
                return null;
            }
        } else {
            // Verify any leading prefix rows before the first non-contiguous position.
            for (int i = 0; i < count && positions[i] == firstPos + i; i++) {
                String nodeKey = requests.get(i).nodeKey();
                if (nodeKey == null || nodeKey.isEmpty()
                    || !domainLookup.matches(nodeKey, planSeq, positions[i])) {
                    return null;
                }
            }
        }
        CommitLog.RingSlot[] bulk = log.reserveSlotsArray(worldId, domainId, planSeq, positions, count);
        if (bulk == null) {
            return null;
        }
        EffectStore.CapacityResult[] preReserved = store.reserveCapacityBatch(refs, maxRecs, maxBytes,
            count);
        Judged okJudged = new Judged(null, declarations, null);
        for (int i = 0; i < count; i++) {
            judgeds[i] = okJudged;
            slots[i] = bulk[i];
        }
        return new SeatRun(requests, judgeds, decided, slots, preReserved,
            preReserved != null, contiguous);
    }

    /** One judged run. Rows already refused carry their answer; every other row waits for
     * {@link SeatRun#admit(int)}, which takes its seat (if the run did not take it together), its
     * effect room and its ticket, in that order. */
    final class SeatRun {
        private final List<CommitTicket.ReserveRequest> requests;
        private final Judged[] judgeds;
        private final ReserveResult[] decided;
        private final CommitLog.RingSlot[] slots;
        private final EffectStore.CapacityResult[] preReserved;
        private final boolean uniformValidated;
        private final boolean uniformContiguous;

        private SeatRun(List<CommitTicket.ReserveRequest> requests, Judged[] judgeds,
                        ReserveResult[] decided, CommitLog.RingSlot[] slots,
                        EffectStore.CapacityResult[] preReserved) {
            this(requests, judgeds, decided, slots, preReserved, false, false);
        }

        private SeatRun(List<CommitTicket.ReserveRequest> requests, Judged[] judgeds,
                        ReserveResult[] decided, CommitLog.RingSlot[] slots,
                        EffectStore.CapacityResult[] preReserved, boolean uniformValidated,
                        boolean uniformContiguous) {
            this.requests = requests;
            this.judgeds = judgeds;
            this.decided = decided;
            this.slots = slots;
            this.preReserved = preReserved;
            this.uniformValidated = uniformValidated;
            this.uniformContiguous = uniformContiguous;
        }

        boolean allPreReserved() {
            return preReserved != null;
        }

        /** Fused admit + beginPublish for a uniform, contiguous, pre-reserved run; mutates nothing
         * and returns false on any edge case so the caller falls back to per-row admission. */
        boolean admitAndBeginPublishBatch(List<CommitTicket> outTickets) {
            return admitAndBeginPublishInto(outTickets, null);
        }

        boolean admitAndBeginPublishArray(CommitTicket[] outTickets) {
            return admitAndBeginPublishInto(null, outTickets);
        }

        private boolean admitAndBeginPublishInto(List<CommitTicket> outList,
                                                 CommitTicket[] outArray) {
            int count = requests.size();
            if (preReserved == null || count <= 1 || Thread.currentThread() != ownerThread) {
                return false;
            }
            CommitTicket.ReserveRequest firstReq = requests.get(0);
            Judged firstJudged = judgeds[0];
            if (decided[0] != null || slots[0] == null || preReserved[0] == null
                || !preReserved[0].admitted() || firstJudged == null
                || firstJudged.range() != null || firstReq == null) {
                return false;
            }
            String worldId = firstReq.worldId();
            String domainId = firstReq.domainId();
            long planSeq = firstReq.planSequence();
            int firstPos = firstReq.position();
            long expectedVer = firstReq.expectedVersion();
            CommitLog.Identity firstId = firstReq.identity();
            if (firstId == null || firstId.schemaVersion() != CommitLog.SCHEMA_TYPED) {
                return false;
            }
            long worldEpoch = firstId.worldEpoch();
            long authGen = firstId.authorizationGeneration();
            FrozenDeclarations decl = firstJudged.declarations();
            long logLife = log.logLifetime();
            long storeId = store.storeId();
            CommitNamespaces.Namespace ctrl = controller();
            long ctrlLife = controller.lifetime();
            long curEpoch = epochs.current();
            if (ctrl.lifetime() != ctrlLife || ctrl.resetEpoch() != curEpoch) {
                return false;
            }
            boolean contiguous = uniformValidated ? uniformContiguous : true;
            if (!uniformValidated) {
                int prevPos = firstPos - 1;
                for (int i = 0; i < count; i++) {
                    if (decided[i] != null || slots[i] == null || preReserved[i] == null
                        || !preReserved[i].admitted()) {
                        return false;
                    }
                    EffectStore.CapacitySlot capSlot = preReserved[i].slot();
                    if (capSlot == null || capSlot.storeId() != storeId) {
                        return false;
                    }
                    Judged j = judgeds[i];
                    if (j == null || j.range() != null || j.declarations() != decl) {
                        return false;
                    }
                    CommitTicket.ReserveRequest req = requests.get(i);
                    CommitLog.Identity id = req.identity();
                    int pos = req.position();
                    if (pos <= prevPos || req.planSequence() != planSeq
                        || req.expectedVersion() != expectedVer
                        || id.schemaVersion() != CommitLog.SCHEMA_TYPED
                        || id.worldEpoch() != worldEpoch
                        || id.authorizationGeneration() != authGen
                        || (req.worldId() != worldId && !worldId.equals(req.worldId()))
                        || (req.domainId() != domainId && !domainId.equals(req.domainId()))) {
                        return false;
                    }
                    if (pos != firstPos + i) {
                        contiguous = false;
                    }
                    prevPos = pos;
                }
            }
            IdentityWitness.Source source = log.identitySource();
            if (source == null || source.liveWorldEpoch(worldId) != worldEpoch) {
                return false;
            }
            IdentityWitness.Authorization auth = source.liveAuthorization(planSeq, ctrl,
                worldId, domainId, firstReq.nodeKey());
            if (!auth.refusal().isEmpty() || !auth.validity().carries()
                || auth.validity().generation() != authGen) {
                return false;
            }
            if (versionSource != null) {
                long rev = versionSource.revisionOf(worldId, domainId);
                if (rev == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED
                    || rev != expectedVer) {
                    return false;
                }
            }
            if (!log.placesRunnableAscending(worldId, domainId, planSeq, firstPos, count)) {
                return false;
            }
            SeatPrefix prefix = decl == null ? null : seatPrefix(decl, worldId, domainId, planSeq);
            if (prefix != null) {
                if (contiguous && prefix.contiguousPositions) {
                    if (prefix.hasPendingBefore(firstPos)) {
                        return false;
                    }
                    prefix.accountContiguous(firstPos, count);
                } else {
                    for (int i = 0; i < count; i++) {
                        prefix.account(requests.get(i).position());
                    }
                    for (int i = 0; i < count; i++) {
                        if (prefix.hasPendingBefore(requests.get(i).position())) {
                            for (int u = 0; u < count; u++) {
                                prefix.unaccount(requests.get(u).position());
                            }
                            return false;
                        }
                    }
                }
            }
            long baseTid = ticketIds.getAndAdd(count);
            for (int i = 0; i < count; i++) {
                CommitTicket.ReserveRequest req = requests.get(i);
                CommitLog.Batch batch = req.cachedBatch();
                if (batch == null) {
                    batch = new CommitLog.Batch(req.worldId(), req.domainId(), req.nodeKey(),
                        req.kind(), req.expectedVersion(), req.writeSetDigest(), req.rows());
                }
                CommitTicket ticket = new CommitTicket(baseTid + i + 1L, logLife,
                    batch, req.identity(), planSeq, req.position(), slots[i],
                    preReserved[i].slot(), ctrl);
                IdentityWitness.Obligation obligation = source.oblige(decl);
                ticketSlots.put(ticket.ticketId(), new TicketSlot(ticket, Phase.PUBLISHING, obligation));
                if (outArray != null) {
                    outArray[i] = ticket;
                } else {
                    outList.add(ticket);
                }
            }
            reserveSuccess += count;
            return true;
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
            EffectStore.CapacityResult room;
            if (preReserved != null && preReserved[index] != null) {
                room = preReserved[index];
            } else {
                CommitTicket.Covered covered = covered(request);
                room = store.reserveCapacity(request.identity().effectRef(),
                    covered.maxRecords(), covered.maxBytes());
            }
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
            accountSeat(judged.declarations(), request.worldId(), request.domainId(),
                request.planSequence(), request.position());
            IdentityWitness.Obligation obligation =
                log.identitySource().oblige(judged.declarations());
            if (judged.range() != null) {
                obligation = IdentityWitness.combine(obligation,
                    log.identitySource().oblige(judged.range()));
            }
            ticketSlots.put(ticket.ticketId(), new TicketSlot(ticket, Phase.RESERVED, obligation));
            reserveSuccess++;
            decided[index] = new ReserveResult(true, null, "reserved", ticket);
            return decided[index];
        }
    }

    /** Takes the run's seats in one call only when every valid row shares a pair and plan and its
     * places rise in request order; otherwise each row takes its seat when it is admitted. The floor
     * a bulk call leaves is then the first row's place, the same floor the per-row order has when
     * that row's turn comes. */
    private void seatRun(List<CommitTicket.ReserveRequest> requests, int[] valid, int validCount,
                         CommitLog.RingSlot[] slots) {
        if (validCount == 0) {
            return;
        }
        CommitTicket.ReserveRequest first = requests.get(valid[0]);
        int previous = Integer.MIN_VALUE;
        int[] positions = new int[validCount];
        for (int at = 0; at < validCount; at++) {
            CommitTicket.ReserveRequest request = requests.get(valid[at]);
            if (!request.worldId().equals(first.worldId())
                || !request.domainId().equals(first.domainId())
                || request.planSequence() != first.planSequence()
                || request.position() <= previous) {
                return;
            }
            previous = request.position();
            positions[at] = previous;
        }
        CommitLog.RingSlot[] bulk = log.reserveSlotsArray(first.worldId(), first.domainId(),
            first.planSequence(), positions, validCount);
        if (bulk == null) {
            return;
        }
        for (int at = 0; at < validCount; at++) {
            slots[valid[at]] = bulk[at];
        }
    }

    private static final class BatchValidationCache {
        final CommitNamespaces.Namespace liveController;
        String worldId;
        String domainId;
        long planSequence = Long.MIN_VALUE;
        CommitNamespaces.Namespace requestController;
        CommitLog.OrderSource.DomainLookup domainLookup;
        CommitLog.BatchPairState pairState;
        long revision = Long.MIN_VALUE;
        FrozenDeclarations declarations;
        IdentityWitness.Authorization authorization;
        Judged okJudged;

        BatchValidationCache(CommitNamespaces.Namespace liveController) {
            this.liveController = liveController;
        }
    }

    private Judged validateCached(CommitTicket.ReserveRequest request, BatchValidationCache cache) {
        if (request == null || !request.prepared() || request.identity() == null
            || request.worldId() == null || request.domainId() == null
            || request.worldId().isEmpty() || request.domainId().isEmpty()
            || request.nodeKey() == null || request.nodeKey().isEmpty() || request.kind() == null) {
            cache.pairState = null;
            return validate(request);
        }
        CommitLog.Identity identity = request.identity();
        CommitNamespaces.Namespace reqCtrl = request.controller();
        if (!identity.declaredTyped() || !CommitLog.supportedSchema(identity.schemaVersion())
            || !CommitLog.liveWorldEpoch(identity.worldEpoch())
            || reqCtrl == null
            || (reqCtrl != cache.requestController && !sameLifecycle(reqCtrl, cache.liveController))
            || identity.authorizationGeneration() == CommitLog.NO_AUTHORIZATION_GENERATION) {
            cache.pairState = null;
            return validate(request);
        }
        String w = request.worldId();
        String d = request.domainId();
        boolean sameKey = request.planSequence() == cache.planSequence
            && (w == cache.worldId || w.equals(cache.worldId))
            && (d == cache.domainId || d.equals(cache.domainId))
            && (reqCtrl == cache.requestController || reqCtrl.equals(cache.requestController));
        if (!sameKey) {
            cache.worldId = w;
            cache.domainId = d;
            cache.planSequence = request.planSequence();
            cache.requestController = reqCtrl;
            cache.domainLookup = plans == null ? null : plans.latestDomainLookup(w, d);
            cache.pairState = log.batchPairState(w, d);
            cache.revision = versionSource == null ? Long.MIN_VALUE
                : versionSource.revisionOf(w, d);
            cache.declarations = log.identitySource().declarations(w, d, request.planSequence());
            cache.authorization = log.identitySource().liveAuthorization(
                request.planSequence(), reqCtrl, w, d, request.nodeKey());
            cache.okJudged = new Judged(null, cache.declarations, null);
        }
        if (cache.domainLookup != null) {
            if (!cache.domainLookup.matches(request.nodeKey(), request.planSequence(),
                request.position())) {
                return Judged.refused(new Refusal(RejectCode.COMMIT_ORDER_VIOLATION, "plan-ref-mismatch"));
            }
        } else {
            CommitLog.Resolved resolved = plans == null ? null
                : plans.resolve(request.worldId(), request.domainId(), request.nodeKey());
            if (resolved == null || resolved.planSequence() != request.planSequence()
                || resolved.position() != request.position()) {
                return Judged.refused(new Refusal(RejectCode.COMMIT_ORDER_VIOLATION, "plan-ref-mismatch"));
            }
        }
        if (versionSource != null && (cache.revision
                == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED
            || cache.revision != request.expectedVersion())) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "state-revision-mismatch"));
        }
        if (cache.pairState.instanceCollides(identity)) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "instance-collision"));
        }
        if (cache.pairState.placeHeld(request.planSequence(), request.position())) {
            return Judged.refused(new Refusal(RejectCode.COMMIT_ORDER_VIOLATION, "duplicate-place"));
        }
        long expectedRef = identity.effectRef();
        int expectedRows = request.rows();
        EffectStore.Effect pub = request.published();
        EffectStore.Effect par = request.partial();
        EffectStore.Effect fail = request.failed();
        if (pub == null || pub.effectRef() != expectedRef
            || pub.normalizedRowCount() != expectedRows
            || par == null || par.effectRef() != expectedRef
            || par.normalizedRowCount() != expectedRows
            || fail == null || fail.effectRef() != expectedRef
            || fail.normalizedRowCount() != expectedRows) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "terminal-payload-mismatch"));
        }
        if (!cache.authorization.admitted()
            || cache.authorization.source().generation() != identity.authorizationGeneration()) {
            return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "authorization-mismatch"));
        }
        return cache.okJudged;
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
        FrozenDeclarations.RangeSeal range = null;
        if (log.identitySource().hasAnyRange()) {
            FrozenDeclarations.Seat seat = new FrozenDeclarations.Seat(request.worldId(),
                request.domainId(), resolved.planSequence(), resolved.position());
            range = log.identitySource().range(seat, identity.chunkPos());
            if (range == null && log.identitySource().hasRange(seat)) {
                // The seat published a range this request names no seal of: no entry-path attribution.
                return Judged.refused(new Refusal(RejectCode.VERSION_MISMATCH, "range-seal-missing"));
            }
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
        if (request.terminalsValidated()) {
            return new CommitTicket.Covered(request.cachedMaxRecords(), request.cachedMaxBytes());
        }
        return covered(request.published(), request.partial(), request.failed());
    }

    static CommitTicket.Covered covered(EffectStore.Effect published, EffectStore.Effect partial,
                                        EffectStore.Effect failed) {
        long bytes = 0L;
        int records = 0;
        String prevOp = null;
        List<String> prevRows = null;
        long prevBase = 0L;
        int prevRecords = 0;
        for (CommitTicket.Terminal terminal : TERMINALS) {
            EffectStore.Effect variant = switch (terminal) {
                case PUBLISHED -> published;
                case PARTIAL -> partial;
                case FAILED -> failed;
            };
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
        TicketSlot slot = ticket == null ? null : ticketSlots.get(ticket.ticketId());
        if (slot == null || slot.ticket != ticket) {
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
        if (slot.phase != Phase.RESERVED) {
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
        slot.phase = Phase.PUBLISHING;
        return true;
    }

    /** Starts an ordered batch of RESERVED tickets sharing one pair, plan and lifecycle under one
     * invariant check; falls back to per-ticket {@link #beginPublish} on any mismatch. */
    boolean beginPublishBatch(List<CommitTicket> batch) {
        int count = batch.size();
        if (count <= 1 || Thread.currentThread() != ownerThread) {
            return false;
        }
        CommitTicket first = batch.get(0);
        if (first == null || first.identity() == null
            || first.identity().schemaVersion() != CommitLog.SCHEMA_TYPED) {
            return false;
        }
        String worldId = first.batch().worldId();
        String domainId = first.batch().domainId();
        long planSeq = first.planSequence();
        long worldEpoch = first.identity().worldEpoch();
        long authGen = first.identity().authorizationGeneration();
        long expectedVer = first.batch().expectedVersion();
        CommitNamespaces.Namespace ctrl = first.controller();
        long logLife = log.logLifetime();
        long storeId = store.storeId();
        long ctrlLife = controller.lifetime();
        long curEpoch = epochs.current();
        if (first.logLifetime() != logLife || first.effectSlot().storeId() != storeId
            || ctrl.lifetime() != ctrlLife || ctrl.resetEpoch() != curEpoch) {
            return false;
        }
        if (frozenValuesMoved(first)) {
            return false;
        }
        if (versionSource != null) {
            long rev = versionSource.revisionOf(worldId, domainId);
            if (rev == io.izzel.arclight.common.prts.kernel.auth.WriteVersionSlots.NOT_CARRIED
                || rev != expectedVer) {
                return false;
            }
        }
        if (!log.placesRunnableBatch(worldId, domainId, planSeq, batch)) {
            return false;
        }
        FrozenDeclarations decl = log.identitySource().declarations(worldId, domainId, planSeq);
        SeatPrefix prefix = decl == null ? null : seatPrefix(decl, worldId, domainId, planSeq);
        TicketSlot[] matchedSlots = new TicketSlot[count];
        int prevPos = Integer.MIN_VALUE;
        for (int i = 0; i < count; i++) {
            CommitTicket t = batch.get(i);
            TicketSlot slot = t == null ? null : ticketSlots.get(t.ticketId());
            if (slot == null || slot.ticket != t
                || slot.phase != Phase.RESERVED
                || t.logLifetime() != logLife || t.effectSlot().storeId() != storeId
                || t.controller().lifetime() != ctrlLife || t.controller().resetEpoch() != curEpoch
                || t.planSequence() != planSeq
                || t.position() <= prevPos
                || t.identity().schemaVersion() != CommitLog.SCHEMA_TYPED
                || t.identity().worldEpoch() != worldEpoch
                || t.identity().authorizationGeneration() != authGen
                || t.batch().expectedVersion() != expectedVer
                || !worldId.equals(t.batch().worldId())
                || !domainId.equals(t.batch().domainId())) {
                return false;
            }
            if (prefix != null && prefix.hasPendingBefore(t.position())) {
                return false;
            }
            matchedSlots[i] = slot;
            prevPos = t.position();
        }
        for (int i = 0; i < count; i++) {
            matchedSlots[i].phase = Phase.PUBLISHING;
        }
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
        private final boolean contiguousPositions;
        private int cursor;
        private int accountHint;

        private SeatPrefix(FrozenDeclarations declarations, String worldId, String domainId,
                           long planSequence) {
            this.declarations = declarations;
            this.planSequence = planSequence;
            boolean hasStored = log.hasStoredSeatsForPlan(worldId, domainId, planSequence);
            boolean hasTickets = !ticketSlots.isEmpty();
            boolean hasDisposed = hasDisposedForPlan(worldId, domainId, planSequence);
            FrozenDeclarations.Entry[] fast = declarations.contiguousEntries(worldId, domainId,
                planSequence);
            if (fast != null) {
                this.positions = null;
                this.entries = fast;
                this.accounted = new boolean[fast.length];
                this.contiguousPositions = true;
                if (hasStored || hasTickets || hasDisposed) {
                    for (int index = 0; index < fast.length; index++) {
                        this.accounted[index] = accountsNow(index, hasStored, hasTickets, hasDisposed);
                    }
                }
                return;
            }
            this.contiguousPositions = false;
            List<FrozenDeclarations.Entry> matched = new ArrayList<>();
            boolean strictlyAscending = true;
            int prevPos = Integer.MIN_VALUE;
            for (FrozenDeclarations.Entry entry : declarations.rawEntries()) {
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
                    this.accounted[index] = (hasStored || hasTickets || hasDisposed)
                        && accountsNow(index, hasStored, hasTickets, hasDisposed);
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
                    this.accounted[index] = (hasStored || hasTickets || hasDisposed)
                        && accountsNow(index, hasStored, hasTickets, hasDisposed);
                    index++;
                }
            }
        }

        private boolean accountsNow(int index) {
            FrozenDeclarations.Seat seat = entries[index].seat();
            return accountsNow(index, true, !ticketSlots.isEmpty(),
                hasDisposedForPlan(seat.worldId(), seat.domainId(), seat.planSequence()));
        }

        private boolean accountsNow(int index, boolean checkStored, boolean checkTickets,
                                    boolean checkDisposed) {
            FrozenDeclarations.Seat seat = entries[index].seat();
            return (checkStored && log.seatStored(seat.worldId(), seat.domainId(),
                    seat.planSequence(), seat.position()))
                || (checkTickets && hasLiveTicket(seat))
                || (checkDisposed && seatDisposed(declarations, entries[index]));
        }

        private boolean hasLiveTicket(FrozenDeclarations.Seat seat) {
            if (ticketSlots.isEmpty()) {
                return false;
            }
            for (TicketSlot slot : ticketSlots.values()) {
                CommitTicket ticket = slot.ticket;
                if (ticket.planSequence() == seat.planSequence()
                    && ticket.position() == seat.position()
                    && ticket.batch().worldId().equals(seat.worldId())
                    && ticket.batch().domainId().equals(seat.domainId())) {
                    return true;
                }
            }
            return false;
        }

        private void accountContiguous(int startPos, int count) {
            int end = Math.min(accounted.length, startPos + count);
            if (startPos < end && startPos >= 0) {
                java.util.Arrays.fill(accounted, startPos, end, true);
            }
        }

        private void account(int position) {
            if (contiguousPositions) {
                if (position >= 0 && position < accounted.length) {
                    accounted[position] = true;
                }
                return;
            }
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
            int index = contiguousPositions
                ? (position >= 0 && position < accounted.length ? position : -1)
                : java.util.Arrays.binarySearch(positions, position);
            if (index >= 0) {
                accounted[index] = false;
                // A seat given back may sit behind the scan point again: a later place must still
                // see it as pending, not as a seat this begin already accounted for.
                cursor = Math.min(cursor, index);
                accountHint = Math.min(accountHint, index);
            }
        }

        private boolean hasPendingBefore(int position) {
            if (contiguousPositions) {
                int limit = Math.min(accounted.length, position);
                while (cursor < limit) {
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
        TicketSlot slot = ticket == null ? null : ticketSlots.get(ticket.ticketId());
        if (slot == null || slot.ticket != ticket) {
            unknownTicket++;
            return new ReleaseResult(false, "unknown-ticket");
        }
        if (ticket.logLifetime() != log.logLifetime()
            || ticket.controller().lifetime() != controller.lifetime()
            || ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            return new ReleaseResult(false, "stale-ticket");
        }
        if (slot.phase != Phase.PUBLISHING) {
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
        long tid = ticket.ticketId();
        if (tid <= maxFinishedTicketId && finished.contains(tid)) {
            doubleFinalize++;
            return refused(RejectCode.COUNTER_MISSING, "already-finalized", outcome.terminal());
        }
        TicketSlot slot = ticketSlots.get(tid);
        if (slot == null || slot.ticket != ticket) {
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
            if (slot.phase == Phase.PUBLISHING) {
                // Its side effect has run and this lifecycle can no longer write its line: the item is
                // carried as one waiting for a disposition, not as a publish still in flight.
                slot.phase = Phase.UNRECORDED;
                pend(ticket, RejectCode.COUNTER_MISSING, "stale-ticket");
            }
            return refused(RejectCode.COUNTER_MISSING, "stale-ticket", outcome.terminal());
        }
        if (slot.phase == Phase.FINISHED) {
            doubleFinalize++;
            return refused(RejectCode.COUNTER_MISSING, "already-finalized", outcome.terminal());
        }
        Phase phase = slot.phase;
        if (phase != Phase.PUBLISHING && phase != Phase.UNRECORDED) {
            requestRefusals++;
            return refused(RejectCode.COMMIT_ORDER_VIOLATION, "not-publishing", outcome.terminal());
        }
        String malformed = malformedOutcome(outcome, ticket);
        if (malformed != null) {
            // A terminal that cannot be read is not a terminal. The item stops reading as a publish and
            // is carried as one whose line is not written, with the reason it is waiting on.
            slot.phase = Phase.UNRECORDED;
            pend(ticket, RejectCode.VERSION_MISMATCH, malformed);
            return refused(RejectCode.VERSION_MISMATCH, malformed, outcome.terminal());
        }
        CommitLog.Verdict verdict;
        try {
            verdict = log.recordTicket(ticket, outcome);
        } catch (RuntimeException | Error thrown) {
            slot.phase = Phase.UNRECORDED;
            pend(ticket, RejectCode.COUNTER_MISSING, "record-threw");
            return refused(RejectCode.COUNTER_MISSING, "record-threw", outcome.terminal());
        }
        if (!verdict.logged()) {
            // The side effect has run and the line is not written. The ticket leaves the publishing
            // state for the one that says so and is readable as an item still waiting for its line;
            // a later call may still write it, and the counters say how often it was tried.
            RejectCode refusedCode = verdict.code() == null ? RejectCode.COUNTER_MISSING : verdict.code();
            slot.phase = Phase.UNRECORDED;
            pend(ticket, refusedCode, "record-refused");
            return refused(refusedCode, "record-refused", outcome.terminal());
        }
        ticketSlots.remove(tid);
        if (!pendings.isEmpty()) {
            pendings.remove(tid);
        }
        remember(tid);
        if (slot.obligation != null) {
            log.holdUnread(slot.obligation);
        }
        finalized++;
        if (UpdateIdentityTrace.on()) {
            UpdateIdentityTrace.line("terminal", "", "ticket=" + tid,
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
        append(new TerminalEntry(tid, ticket.identity().effectRef(),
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

    /** Writes an ordered run of clean publishing tickets in one EffectStore/CommitLog batch. Falls
     * back seamlessly to per-ticket {@link #finalize} if any ticket requires individual handling. */
    public List<FinalizeResult> finalizeBatch(List<CommitTicket> batchTickets,
                                              List<CommitTicket.Outcome> batchOutcomes) {
        int count = batchTickets.size();
        if (count <= 1 || Thread.currentThread() != ownerThread) {
            List<FinalizeResult> single = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                single.add(finalize(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return single;
        }
        long currentEpoch = epochs.current();
        long currentLogLife = log.logLifetime();
        long currentStoreId = store.storeId();
        long currentCtrlLife = controller.lifetime();
        long maxFin = maxFinishedTicketId;
        TicketSlot[] matchedSlots = new TicketSlot[count];
        boolean allClean = true;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            CommitTicket.Outcome outcome = batchOutcomes.get(i);
            if (ticket == null || outcome == null) {
                allClean = false;
                break;
            }
            long tid = ticket.ticketId();
            if (tid <= maxFin && finished.contains(tid)) {
                allClean = false;
                break;
            }
            TicketSlot slot = ticketSlots.get(tid);
            if (slot == null || slot.ticket != ticket
                || slot.phase != Phase.PUBLISHING
                || ticket.logLifetime() != currentLogLife
                || ticket.effectSlot().storeId() != currentStoreId
                || ticket.controller().lifetime() != currentCtrlLife
                || ticket.controller().resetEpoch() != currentEpoch
                || malformedOutcome(outcome, ticket) != null) {
                allClean = false;
                break;
            }
            matchedSlots[i] = slot;
        }
        if (!allClean) {
            List<FinalizeResult> fallback = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                fallback.add(finalize(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return fallback;
        }
        List<CommitLog.Verdict> verdicts;
        try {
            verdicts = log.recordTicketBatch(batchTickets, batchOutcomes);
        } catch (RuntimeException | Error thrown) {
            List<FinalizeResult> fallback = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                fallback.add(finalize(batchTickets.get(i), batchOutcomes.get(i)));
            }
            return fallback;
        }
        boolean traceOn = UpdateIdentityTrace.on();
        boolean hasPendings = !pendings.isEmpty();
        List<FinalizeResult> results = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            CommitTicket.Outcome outcome = batchOutcomes.get(i);
            CommitLog.Verdict verdict = verdicts.get(i);
            TicketSlot slot = matchedSlots[i];
            long tid = ticket.ticketId();
            if (!verdict.logged()) {
                RejectCode refusedCode = verdict.code() == null ? RejectCode.COUNTER_MISSING
                    : verdict.code();
                slot.phase = Phase.UNRECORDED;
                pend(ticket, refusedCode, "record-refused");
                results.add(refused(refusedCode, "record-refused", outcome.terminal()));
                continue;
            }
            ticketSlots.remove(tid);
            if (hasPendings) {
                pendings.remove(tid);
            }
            remember(tid);
            if (slot.obligation != null) {
                log.holdUnread(slot.obligation);
            }
            finalized++;
            if (traceOn) {
                UpdateIdentityTrace.line("terminal", "", "ticket=" + tid,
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
            append(new TerminalEntry(tid, ticket.identity().effectRef(),
                outcome.terminal().name(), ticket.planSequence(), ticket.position(),
                outcome.unitCount(), successBatch, outcome.note()));
            if (versionSource != null && outcome.terminal() == CommitTicket.Terminal.PUBLISHED) {
                versionSource.advance(ticket.batch().worldId(), ticket.batch().domainId());
            }
            results.add(new FinalizeResult(true, null, "recorded", outcome.terminal(), successBatch,
                outcome.unitCount()));
        }
        return results;
    }

    /** Zero-allocation batch finalization for an all-PUBLISHED clean run; returns false without
     * mutating state if any precondition fails so the caller falls back to {@link #finalizeBatch}. */
    boolean finalizeBatchPublished(List<CommitTicket> batchTickets,
                                   List<CommitTicket.Outcome> batchOutcomes,
                                   long[] outTotalUnits) {
        return finalizeBatchPublished(batchTickets, batchOutcomes, outTotalUnits, false);
    }

    boolean finalizeBatchPublished(List<CommitTicket> batchTickets,
                                   List<CommitTicket.Outcome> batchOutcomes,
                                   long[] outTotalUnits, boolean consumeImmediately) {
        int count = batchTickets.size();
        if (count <= 1 || Thread.currentThread() != ownerThread) {
            return false;
        }
        long currentEpoch = epochs.current();
        long currentLogLife = log.logLifetime();
        long currentStoreId = store.storeId();
        long currentCtrlLife = controller.lifetime();
        long maxFin = maxFinishedTicketId;
        if (scratchMatchedSlots.length < count) {
            scratchMatchedSlots = new TicketSlot[count];
        }
        TicketSlot[] matchedSlots = scratchMatchedSlots;
        long firstTid = batchTickets.get(0) == null ? Long.MIN_VALUE : batchTickets.get(0).ticketId();
        boolean contiguousTids = firstTid != Long.MIN_VALUE;
        boolean anyObligation = false;
        String firstWorld = null;
        String firstDomain = null;
        boolean uniformPair = versionSource != null;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            CommitTicket.Outcome outcome = batchOutcomes.get(i);
            if (ticket == null || outcome == null
                || outcome.terminal() != CommitTicket.Terminal.PUBLISHED) {
                return false;
            }
            long tid = ticket.ticketId();
            if (contiguousTids && tid != firstTid + i) {
                contiguousTids = false;
            }
            if (tid <= maxFin && finished.contains(tid)) {
                return false;
            }
            TicketSlot slot = ticketSlots.get(tid);
            if (slot == null || slot.ticket != ticket
                || slot.phase != Phase.PUBLISHING
                || ticket.logLifetime() != currentLogLife
                || ticket.effectSlot().storeId() != currentStoreId
                || ticket.controller().lifetime() != currentCtrlLife
                || ticket.controller().resetEpoch() != currentEpoch
                || malformedOutcome(outcome, ticket) != null) {
                return false;
            }
            if (slot.obligation != null) {
                anyObligation = true;
            }
            if (uniformPair) {
                String w = ticket.batch().worldId();
                String d = ticket.batch().domainId();
                if (i == 0) {
                    firstWorld = w;
                    firstDomain = d;
                } else if ((w != firstWorld && !java.util.Objects.equals(firstWorld, w))
                    || (d != firstDomain && !java.util.Objects.equals(firstDomain, d))) {
                    uniformPair = false;
                }
            }
            matchedSlots[i] = slot;
        }
        if (!log.recordTicketBatchPublished(batchTickets, batchOutcomes, consumeImmediately)) {
            java.util.Arrays.fill(matchedSlots, 0, count, null);
            return false;
        }
        boolean traceOn = UpdateIdentityTrace.on();
        boolean hasPendings = !pendings.isEmpty();
        boolean bulkEvictLedger = count >= LEDGER_LIMIT;
        int ledgerStart = bulkEvictLedger ? count - LEDGER_LIMIT : 0;
        if (bulkEvictLedger) {
            ledgerEvicted += ledger.size() + ledgerStart;
            ledger.clear();
            finished.clear();
        }
        if (contiguousTids) {
            ticketSlots.removeContiguous(firstTid, count);
        }
        long units = 0L;
        for (int i = 0; i < count; i++) {
            CommitTicket ticket = batchTickets.get(i);
            CommitTicket.Outcome outcome = batchOutcomes.get(i);
            TicketSlot slot = matchedSlots[i];
            matchedSlots[i] = null;
            long tid = ticket.ticketId();
            if (!contiguousTids) {
                ticketSlots.remove(tid);
            }
            if (hasPendings) {
                pendings.remove(tid);
            }
            if (bulkEvictLedger) {
                if (tid > maxFinishedTicketId) {
                    maxFinishedTicketId = tid;
                }
                if (i >= ledgerStart) {
                    finished.add(tid);
                }
            } else {
                remember(tid);
            }
            if (anyObligation && slot.obligation != null) {
                log.holdUnread(slot.obligation);
            }
            if (traceOn) {
                UpdateIdentityTrace.line("terminal", "", "ticket=" + tid,
                    "terminal=PUBLISHED", "unit=" + outcome.unitCount());
            }
            units += outcome.unitCount();
            if (i >= ledgerStart) {
                TerminalEntry entry = new TerminalEntry(tid, ticket.identity().effectRef(),
                    "PUBLISHED", ticket.planSequence(), ticket.position(),
                    outcome.unitCount(), 1, outcome.note());
                if (bulkEvictLedger) {
                    ledger.addLast(entry);
                } else {
                    append(entry);
                }
            }
            if (versionSource != null && !uniformPair) {
                versionSource.advance(ticket.batch().worldId(), ticket.batch().domainId());
            }
        }
        if (versionSource != null && uniformPair) {
            versionSource.advanceBy(firstWorld, firstDomain, count);
        }
        finalized += count;
        publishedTotal += count;
        unitTotal += units;
        outTotalUnits[0] = units;
        return true;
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
        TicketSlot slot = ticketSlots.get(ticket.ticketId());
        if (slot == null || slot.ticket != ticket) {
            if (ticket.ticketId() <= maxFinishedTicketId && finished.contains(ticket.ticketId())) {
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
        Phase phase = slot.phase;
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
        ticketSlots.remove(ticket.ticketId());
        pendings.remove(ticket.ticketId());
        if (slot.obligation != null) {
            log.holdUnread(slot.obligation);
        }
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
        TicketSlot slot = ticket == null ? null : ticketSlots.get(ticket.ticketId());
        if (slot == null || slot.ticket != ticket) {
            unknownTicket++;
            return new ReleaseResult(false, "unknown-ticket");
        }
        if (ticket.controller().resetEpoch() != epochs.current()) {
            staleRefusals++;
            return new ReleaseResult(false, "stale-ticket");
        }
        Phase phase = slot.phase;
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
        TicketSlot slot = ticket == null ? null : ticketSlots.get(ticket.ticketId());
        if (slot == null || slot.ticket != ticket || slot.phase != Phase.RESERVED) {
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
        TicketSlot removed = ticketSlots.remove(ticket.ticketId());
        pendings.remove(ticket.ticketId());
        // A reservation that wrote no line owes no freeze: the obligation ends with the ticket.
        if (removed != null && removed.obligation != null) {
            removed.obligation.settle();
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
        if (ticketId > maxFinishedTicketId) {
            maxFinishedTicketId = ticketId;
        }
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
        maxFinishedTicketId = Long.MIN_VALUE;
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
        maxFinishedTicketId = Long.MIN_VALUE;
        return new CloseResult(givenBack, pendings.size(), publishing());
    }

    /** Gives back every reservation of this holder that never published and writes one terminal
     * entry for each. What it gave back is counted as released: the balance of the lifecycle closes
     * over a reset and over a close alike. */
    private int giveBackUnpublished(String state, String note) {
        List<CommitTicket> voided = new ArrayList<>();
        for (TicketSlot slot : ticketSlots.values()) {
            if (slot.phase == Phase.RESERVED) {
                voided.add(slot.ticket);
            }
        }
        voided.sort(java.util.Comparator.comparingLong(CommitTicket::ticketId));
        for (CommitTicket ticket : voided) {
            giveBack(ticket);
            released++;
            resetVoided++;
            append(new TerminalEntry(ticket.ticketId(), ticket.identity().effectRef(), state,
                ticket.planSequence(), ticket.position(), 0, 0, note));
        }
        return voided.size();
    }

    /** The reservations still in flight, by the state they are in. */
    public int outstanding() {
        return ticketSlots.size();
    }

    /** The lines whose side effect is running right now. An item whose record was refused is not
     * one of them: it waits for a disposition and is read through {@link #pendingDispositions()}. */
    public int publishing() {
        int count = 0;
        for (TicketSlot slot : ticketSlots.values()) {
            if (slot.phase == Phase.PUBLISHING) {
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
        TicketSlot slot = ticketSlots.get(ticketId);
        return slot == null ? null : slot.ticket;
    }

    /** The entries this holder keeps for the reservations in flight: an ended ticket leaves none
     * behind, so the table cannot grow with the number of lines a lifecycle took. */
    public int stateEntries() {
        return ticketSlots.size() * 2 + pendings.size();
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
