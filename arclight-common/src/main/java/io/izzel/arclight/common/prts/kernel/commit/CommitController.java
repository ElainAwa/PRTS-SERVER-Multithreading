/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.commit;

import io.izzel.arclight.common.prts.kernel.codes.RejectCode;

import java.util.ArrayList;
import java.util.List;

/** The one control path of a controlled write: validate, reserve, publish, finalize, record. The first
 * two steps happen before the first side effect, so an order or a capacity refusal leaves the action
 * uncalled; the last two happen whatever it did, so every line ends exactly once. The action is handed
 * in, and the controller is confined to the owner thread of the reservations it judges. A build without
 * an action refuses a request before the reservation is touched instead of reporting a run that never
 * happened. Ending the lifecycle of a log is not expressible here at all. */
public final class CommitController {

    /** What one publish action is. It reports the state it reached and the units it published. */
    @FunctionalInterface
    public interface Publisher {

        CommitTicket.Outcome publish(CommitTicket ticket);
    }

    /** The name a publisher reports for the wiring diagnostics, so a real native binding is not
     * reported as the synthetic action it replaces. A publisher that does not name itself keeps the
     * legacy label. */
    public interface PublisherName {

        String wiring();
    }

    /** What one controlled write did. */
    public record SubmitResult(boolean admitted, CommitTicket.Terminal terminal, RejectCode code,
                               String diagnostic, int successBatch, long unitCount,
                               CommitTicket ticket) {
    }

    /** The two halves of a controlled write whose body runs somewhere other than the caller: the
     * reservation and the start are taken here, the terminal is written when the real body answered.
     * Between the halves the ticket stays PUBLISHING and its seat stays held. */
    public record BeginResult(boolean admitted, CommitTicket ticket, RejectCode code,
                              String diagnostic) {
    }

    /** What one reset of the lifecycle did, or why it did not happen. */
    public record ResetDecision(boolean granted, String reason, int voided, int publishing, long epoch) {
    }

    private final CommitReservation reservations;
    private final Publisher publisher;
    private int publishDepth;
    private long submits;
    private long notWiredRefusals;
    private long supplierCalls;
    private long acceptedPublished;
    private long publishedUnits;
    private long refusals;
    private long refusedStarts;
    private long publishFailures;
    private long resetReentrantRefusals;
    private long resetWhilePublishing;
    private long resetPendingDispositions;
    private long resetOffThread;
    private long resetHandOffs;
    private long resets;
    private long deferredResets;
    private long resetClosedRefusals;
    private long closeCalls;
    private long dispositionGateRefusals;

    /** The owner is asked of the reservations on every call: a holder that re-bound would otherwise
     * be judged by a thread the controller remembered. */
    public CommitController(CommitReservation reservations, Publisher publisher) {
        this.reservations = reservations;
        this.publisher = publisher;
    }

    private volatile CommitLane lane;

    /** Routes the calls that write commit state to one lane. Without an attached lane the calls run
     * on the caller, exactly as before. */
    public void attachLane(CommitLane lane) {
        this.lane = lane;
    }

    public void detachLane() {
        this.lane = null;
    }

    /** Whether calls that write commit state are handed to a lane. */
    public boolean laneAttached() {
        return lane != null;
    }

    private <T> T onLane(java.util.function.Supplier<T> work) {
        CommitLane current = lane;
        if (current == null || current.onLaneThread()) {
            return work.get();
        }
        return current.call(work::get);
    }

    public CommitReservation reservations() {
        return reservations;
    }

    /** The publish action this controller runs: absent, synthetic, or a named production binding. */
    public String publisherWiring() {
        if (publisher == null) {
            return "NONE";
        }
        if (publisher instanceof PublisherName named) {
            return named.wiring();
        }
        return "SYNTHETIC";
    }

    /** Whether this build has an action to run: bound and able to run are two columns. */
    public boolean executable() {
        return publisher != null;
    }

    /** Runs the whole path for one controlled write, on the owner thread. A build with no action
     * refuses the request after the owner is judged and before anything is moved. */
    public SubmitResult submit(CommitTicket.ReserveRequest request) {
        if (!reservations.ownsThread()) {
            refusals++;
            return new SubmitResult(false, null, RejectCode.COUNTER_MISSING, "off-owner-thread", 0, 0L,
                null);
        }
        if (publisher == null) {
            notWiredRefusals++;
            return new SubmitResult(false, null, RejectCode.NATIVE_UNDECLARED, "not-wired", 0, 0L,
                null);
        }
        String gate = dispositionGateReason();
        if (!gate.isEmpty()) {
            // An item whose side effect ran and whose line is not written is not left behind by the work
            // after it: a request for a new line is refused here, counted, until its owner hands that item
            // its line at the same safe point a reset waits at.
            dispositionGateRefusals++;
            return new SubmitResult(false, null, RejectCode.QUEUE_CAP_EXCEEDED, gate, 0, 0L, null);
        }
        BeginResult begin = beginControl(request);
        if (!begin.admitted()) {
            return new SubmitResult(false, begin.ticket() == null ? null : null, begin.code(),
                begin.diagnostic(), 0, 0L, begin.ticket());
        }
        CommitTicket.Outcome outcome = publish(begin.ticket(), request);
        return finishControl(begin.ticket(), outcome);
    }

    /** Takes the reservation and the start of one controlled write. The caller must run the real body
     * and hand its outcome to {@link #finishControl}; nothing is reported as written here. */
    public BeginResult beginControl(CommitTicket.ReserveRequest request) {
        return onLane(() -> beginControlDirect(request));
    }

    private BeginResult beginControlDirect(CommitTicket.ReserveRequest request) {
        if (!reservations.ownsThread()) {
            refusals++;
            return new BeginResult(false, null, RejectCode.COUNTER_MISSING, "off-owner-thread");
        }
        if (publisher == null) {
            notWiredRefusals++;
            return new BeginResult(false, null, RejectCode.NATIVE_UNDECLARED, "not-wired");
        }
        String gate = dispositionGateReason();
        if (!gate.isEmpty()) {
            dispositionGateRefusals++;
            return new BeginResult(false, null, RejectCode.QUEUE_CAP_EXCEEDED, gate);
        }
        submits++;
        CommitReservation.ReserveResult reserved = reservations.reserve(request);
        if (!reserved.admitted()) {
            refusals++;
            return new BeginResult(false, null, reserved.code(), reserved.diagnostic());
        }
        CommitTicket ticket = reserved.ticket();
        if (!reservations.beginPublish(ticket)) {
            reservations.release(ticket, CommitTicket.ReleaseReason.CANCELLED);
            refusals++;
            refusedStarts++;
            return new BeginResult(false, ticket, RejectCode.COMMIT_ORDER_VIOLATION,
                "publish-not-started");
        }
        return new BeginResult(true, ticket, null, "publishing");
    }

    /** Takes the reservations and the starts of one ordered run of rows. Each row keeps its own
     * ticket and start; the counters and refusal shapes are the ones the one-row calls give, in
     * request order. */
    public List<BeginResult> beginControlBatch(List<CommitTicket.ReserveRequest> requests) {
        return onLane(() -> beginControlBatchDirect(requests));
    }

    /** Zero-allocation fast begin path for a uniform batch; writes admitted tickets directly into
     * {@code outTickets[0..count-1]} and returns true on full admission, or returns false without
     * mutating controller counters when any row needs the per-row {@link #beginControlBatch} path. */
    public boolean beginControlBatchFast(List<CommitTicket.ReserveRequest> requests,
                                         CommitTicket[] outTickets) {
        CommitLane current = lane;
        if (current == null || current.onLaneThread()) {
            return beginControlBatchFastDirect(requests, outTickets);
        }
        return current.call(() -> beginControlBatchFastDirect(requests, outTickets));
    }

    private boolean beginControlBatchFastDirect(List<CommitTicket.ReserveRequest> requests,
                                                CommitTicket[] outTickets) {
        if (requests == null || outTickets == null) {
            return false;
        }
        int count = requests.size();
        if (count <= 1 || outTickets.length < count || !reservations.ownsThread()
            || publisher == null || !dispositionGateReason().isEmpty()) {
            return false;
        }
        if (reservations.tryReserveAndBeginPublishUniform(requests, outTickets)) {
            submits += count;
            return true;
        }
        return false;
    }

    private List<BeginResult> beginControlBatchDirect(List<CommitTicket.ReserveRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }
        int count = requests.size();
        if (!reservations.ownsThread()) {
            refusals += count;
            List<BeginResult> refused = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                refused.add(new BeginResult(false, null, RejectCode.COUNTER_MISSING,
                    "off-owner-thread"));
            }
            return refused;
        }
        if (publisher == null) {
            notWiredRefusals += count;
            List<BeginResult> refused = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                refused.add(new BeginResult(false, null, RejectCode.NATIVE_UNDECLARED, "not-wired"));
            }
            return refused;
        }
        String gate = dispositionGateReason();
        if (!gate.isEmpty()) {
            dispositionGateRefusals += count;
            List<BeginResult> refused = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                refused.add(new BeginResult(false, null, RejectCode.QUEUE_CAP_EXCEEDED, gate));
            }
            return refused;
        }
        submits += count;
        // Room and start are taken one row at a time: a row whose start is refused gives its room
        // back before the next row asks for one, exactly as one beginControl call per row would.
        CommitReservation.SeatRun run = reservations.inspect(requests);
        List<BeginResult> answers = new ArrayList<>(count);
        if (count > 1 && run.allPreReserved()) {
            List<CommitTicket> admittedTickets = new ArrayList<>(count);
            if (run.admitAndBeginPublishBatch(admittedTickets)) {
                for (int index = 0; index < count; index++) {
                    answers.add(new BeginResult(true, admittedTickets.get(index), null, "publishing"));
                }
                return answers;
            }
            admittedTickets.clear();
            List<CommitReservation.ReserveResult> reservedList = new ArrayList<>(count);
            boolean allAdmitted = true;
            for (int index = 0; index < count; index++) {
                CommitReservation.ReserveResult result = run.admit(index);
                reservedList.add(result);
                if (result.admitted()) {
                    admittedTickets.add(result.ticket());
                } else {
                    allAdmitted = false;
                }
            }
            if (allAdmitted && reservations.beginPublishBatch(admittedTickets)) {
                for (int index = 0; index < count; index++) {
                    answers.add(new BeginResult(true, admittedTickets.get(index), null, "publishing"));
                }
                return answers;
            }
            for (int index = 0; index < count; index++) {
                CommitReservation.ReserveResult result = reservedList.get(index);
                if (!result.admitted()) {
                    refusals++;
                    answers.add(new BeginResult(false, result.ticket(), result.code(),
                        result.diagnostic()));
                    continue;
                }
                CommitTicket ticket = result.ticket();
                if (!reservations.beginPublish(ticket)) {
                    reservations.release(ticket, CommitTicket.ReleaseReason.CANCELLED);
                    refusals++;
                    refusedStarts++;
                    answers.add(new BeginResult(false, ticket, RejectCode.COMMIT_ORDER_VIOLATION,
                        "publish-not-started"));
                    continue;
                }
                answers.add(new BeginResult(true, ticket, null, "publishing"));
            }
            return answers;
        }
        for (int index = 0; index < count; index++) {
            CommitReservation.ReserveResult result = run.admit(index);
            if (!result.admitted()) {
                refusals++;
                answers.add(new BeginResult(false, result.ticket(), result.code(),
                    result.diagnostic()));
                continue;
            }
            CommitTicket ticket = result.ticket();
            if (!reservations.beginPublish(ticket)) {
                reservations.release(ticket, CommitTicket.ReleaseReason.CANCELLED);
                refusals++;
                refusedStarts++;
                answers.add(new BeginResult(false, ticket, RejectCode.COMMIT_ORDER_VIOLATION,
                    "publish-not-started"));
                continue;
            }
            answers.add(new BeginResult(true, ticket, null, "publishing"));
        }
        return answers;
    }

    /** Gives back a begun ticket whose dispatch was refused before the body entered: the caller
     * proves no effect ran and no shared access was taken. An uncertain start keeps its obligation. */
    public boolean abandonControl(CommitTicket ticket, String diagnostic) {
        return onLane(() -> abandonControlDirect(ticket, diagnostic));
    }

    private boolean abandonControlDirect(CommitTicket ticket, String diagnostic) {
        if (!reservations.ownsThread()) {
            refusals++;
            return false;
        }
        return reservations.abandonUnstarted(ticket, diagnostic).released();
    }

    /** Writes the terminal line of a begun controlled write after its real body answered. */
    public SubmitResult finishControl(CommitTicket ticket, CommitTicket.Outcome outcome) {
        return onLane(() -> finishControlDirect(ticket, outcome));
    }

    private SubmitResult finishControlDirect(CommitTicket ticket, CommitTicket.Outcome outcome) {
        if (!reservations.ownsThread()) {
            refusals++;
            return new SubmitResult(false, null, RejectCode.COUNTER_MISSING, "off-owner-thread", 0,
                0L, ticket);
        }
        if (ticket == null || outcome == null) {
            refusals++;
            return new SubmitResult(false, null, RejectCode.COUNTER_MISSING, "finish-incomplete", 0,
                0L, ticket);
        }
        CommitReservation.FinalizeResult done = reservations.finalize(ticket, outcome);
        if (done.finalized() && done.terminal() == CommitTicket.Terminal.PUBLISHED) {
            acceptedPublished++;
            publishedUnits += done.unitCount();
        }
        return new SubmitResult(done.finalized(), done.terminal(), done.code(), done.diagnostic(),
            done.successBatch(), done.unitCount(), ticket);
    }

    /** Hands one published effect record to the published archive and frees its live room. */
    /** One row whose terminal line is ready to be written. */
    public record Finish(CommitTicket ticket, CommitTicket.Outcome outcome) {
    }

    /** Writes the terminal lines of one run in order, with one lane hop for the whole run. */
    public List<SubmitResult> finishControlBatch(List<Finish> finishes) {
        return onLane(() -> finishControlBatchDirect(finishes));
    }

    /** Zero-allocation fast path for an all-PUBLISHED batch; returns true if every item was
     * recorded as PUBLISHED, or false without mutating state so the caller falls back to
     * {@link #finishControlBatch(List)}. */
    public boolean finishControlBatchPublished(List<CommitTicket> tickets,
                                               List<CommitTicket.Outcome> outcomes) {
        return finishControlBatchPublished(tickets, outcomes, false);
    }

    /** Zero-allocation fast path for an all-PUBLISHED batch with optional immediate archival into
     * the consumed ring when the caller has already verified that every row will consume cleanly. */
    public boolean finishControlBatchPublished(List<CommitTicket> tickets,
                                               List<CommitTicket.Outcome> outcomes,
                                               boolean consumeImmediately) {
        CommitLane current = lane;
        if (current == null || current.onLaneThread()) {
            return finishControlBatchPublishedDirect(tickets, outcomes, consumeImmediately);
        }
        return current.call(() -> finishControlBatchPublishedDirect(tickets, outcomes,
            consumeImmediately));
    }

    private boolean finishControlBatchPublishedDirect(List<CommitTicket> tickets,
                                                      List<CommitTicket.Outcome> outcomes,
                                                      boolean consumeImmediately) {
        if (tickets == null || outcomes == null || tickets.size() != outcomes.size()
            || tickets.size() <= 1 || !reservations.ownsThread()) {
            return false;
        }
        long[] totalUnits = new long[1];
        if (!reservations.finalizeBatchPublished(tickets, outcomes, totalUnits,
            consumeImmediately)) {
            return false;
        }
        acceptedPublished += tickets.size();
        publishedUnits += totalUnits[0];
        return true;
    }

    private List<SubmitResult> finishControlBatchDirect(List<Finish> finishes) {
        if (finishes == null || finishes.isEmpty()) {
            return List.of();
        }
        int count = finishes.size();
        if (count == 1 || !reservations.ownsThread()) {
            List<SubmitResult> answers = new ArrayList<>(count);
            for (Finish finish : finishes) {
                answers.add(finishControlDirect(finish.ticket(), finish.outcome()));
            }
            return answers;
        }
        List<CommitTicket> tickets = new ArrayList<>(count);
        List<CommitTicket.Outcome> outcomes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Finish finish = finishes.get(i);
            if (finish.ticket() == null || finish.outcome() == null) {
                List<SubmitResult> answers = new ArrayList<>(count);
                for (Finish f : finishes) {
                    answers.add(finishControlDirect(f.ticket(), f.outcome()));
                }
                return answers;
            }
            tickets.add(finish.ticket());
            outcomes.add(finish.outcome());
        }
        List<CommitReservation.FinalizeResult> doneList = reservations.finalizeBatch(tickets, outcomes);
        List<SubmitResult> answers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            CommitReservation.FinalizeResult done = doneList.get(i);
            if (done.finalized() && done.terminal() == CommitTicket.Terminal.PUBLISHED) {
                acceptedPublished++;
                publishedUnits += done.unitCount();
            }
            answers.add(new SubmitResult(done.finalized(), done.terminal(), done.code(),
                done.diagnostic(), done.successBatch(), done.unitCount(), tickets.get(i)));
        }
        return answers;
    }

    public boolean[] consumePublishedBatch(List<CommitTicket> tickets) {
        return onLane(() -> reservations.consumePublishedBatch(tickets));
    }

    public boolean consumePublished(CommitTicket ticket) {
        return onLane(() -> reservations.consumePublished(ticket));
    }

    private CommitTicket.Outcome publish(CommitTicket ticket, CommitTicket.ReserveRequest request) {
        if (publisher == null) {
            // Unreachable: submit refuses such a request before it reserves anything. Stood where a
            // missing action was once turned into a terminal line.
            throw new IllegalStateException("a request was admitted with no publish action to run");
        }
        publishDepth++;
        try {
            supplierCalls++;
            CommitTicket.Outcome reported = publisher.publish(ticket);
            if (reported != null) {
                return reported;
            }
            // An action that answered nothing may have written what it was doing: the reach of the
            // effect is unknown, so the terminal is the partial one and carries the partial payload. A
            // failure would claim nothing happened, which the silent action does not say.
            return new CommitTicket.Outcome(CommitTicket.Terminal.PARTIAL,
                request.partial().operationKind(), request.partial().rows(), 0, "publisher-silent");
        } catch (RuntimeException | Error failure) {
            // An action that threw may already have written what it was doing. What it reached is not
            // known here, so the terminal is the partial one: a failure would claim nothing happened.
            publishFailures++;
            return new CommitTicket.Outcome(CommitTicket.Terminal.PARTIAL,
                request.partial().operationKind(), request.partial().rows(), 0, "publisher-threw");
        } finally {
            publishDepth--;
        }
    }

    /** The owner safe point of a reset, entered only when nothing is publishing and no item waits for a
     * disposition. What the holder of the log does with a granted decision comes after it. */
    public ResetDecision enterReset() {
        return onLane(this::enterResetDirect);
    }

    private ResetDecision enterResetDirect() {
        ResetDecision refusal = refuseReset();
        if (refusal != null) {
            return refusal;
        }
        CommitReservation.ResetResult onReset = reservations.onReset();
        long epoch = reservations.advanceReset();
        resets++;
        return new ResetDecision(true, "reset-at-safe-point", onReset.voided(), onReset.publishing(),
            epoch);
    }

    private ResetDecision refuseReset() {
        long epoch = epoch();
        if (!reservations.ownsThread()) {
            // Taken over rather than dropped: the caller knows the generation it read has not moved.
            resetOffThread++;
            resetHandOffs++;
            deferredResets++;
            return new ResetDecision(false, "off-owner-thread", 0, reservations.publishing(), epoch);
        }
        if (reservations.closed()) {
            // A close is terminal: no generation starts after it, so no safe point could carry it.
            resetClosedRefusals++;
            return new ResetDecision(false, "lifecycle-closed", 0, reservations.publishing(), epoch);
        }
        if (publishDepth > 0) {
            resetReentrantRefusals++;
            deferredResets++;
            return new ResetDecision(false, "reentrant-publish", 0, reservations.publishing(), epoch);
        }
        if (reservations.publishing() > 0) {
            resetWhilePublishing++;
            deferredResets++;
            return new ResetDecision(false, "publishing-in-flight", 0, reservations.publishing(), epoch);
        }
        if (reservations.pendingCount() > 0) {
            // A reset ends the generation such an item was minted under, and with it the window where
            // its owner can still hand it a line. The reset waits for that disposition.
            resetPendingDispositions++;
            deferredResets++;
            return new ResetDecision(false, "pending-dispositions", 0, reservations.publishing(), epoch);
        }
        return null;
    }

    /** Ends this controller: nothing new is taken, what never published is given back, and what may
     * have run keeps its room and stays readable. A second close gives back nothing. */
    public CommitReservation.CloseResult close() {
        return onLane(this::closeDirect);
    }

    private CommitReservation.CloseResult closeDirect() {
        closeCalls++;
        return reservations.close();
    }

    /** Marks one seat disposed without an effect; the lane owns the reservation that records it. */
    public CommitReservation.DispositionResult disposeNoEffect(FrozenDeclarations declarations,
                                                               FrozenDeclarations.Entry entry,
                                                               String nativeCause) {
        return onLane(() -> reservations.disposeNoEffect(declarations, entry, nativeCause));
    }

    /** How often this controller was asked to close, next to the room the newest call gave back. */
    public long closeCalls() {
        return closeCalls;
    }

    public long epoch() {
        return reservations.epoch();
    }

    public long submits() {
        return submits;
    }

    /** How often a request was refused because this build has no publish action to run it. */
    public long notWiredRefusals() {
        return notWiredRefusals;
    }

    /** How often the publish action was called. In this build that action is synthetic. */
    public long supplierCalls() {
        return supplierCalls;
    }

    public long acceptedPublished() {
        return acceptedPublished;
    }

    /** The physical units the accepted lines reported, summed from the unit count they declared. */
    public long publishedUnits() {
        return publishedUnits;
    }

    public long refusals() {
        return refusals;
    }

    /** The side effects that were not started because the holder refused to begin them. */
    public long refusedStarts() {
        return refusedStarts;
    }

    public long publishFailures() {
        return publishFailures;
    }

    public long resetReentrantRefusals() {
        return resetReentrantRefusals;
    }

    public long resetWhilePublishing() {
        return resetWhilePublishing;
    }

    /** How often a reset was refused for an item that still waits for its terminal line. */
    public long resetPendingDispositions() {
        return resetPendingDispositions;
    }

    /** How often a reset was refused because the lifecycle of this controller was already closed. */
    public long resetClosedRefusals() {
        return resetClosedRefusals;
    }

    public long resetOffThread() {
        return resetOffThread;
    }

    public long resetHandOffs() {
        return resetHandOffs;
    }

    public long resets() {
        return resets;
    }

    /** How often a reset was refused where it was asked for and left to be carried out later. */
    public long deferredResets() {
        return deferredResets;
    }


    public int dispositionCount() {
        return reservations.pendingCount();
    }

    /** Why this controller takes no new work, or an empty string while it does. A closed chain takes
     * nothing by construction; one that owes a disposition takes nothing until the item is disposed of, so
     * the debt cannot grow behind the one already owed. */
    public String dispositionGateReason() {
        if (reservations.closed()) {
            return "lifecycle-closed";
        }
        if (reservations.pendingCount() == 0) {
            return "";
        }
        EffectStore store = reservations.store();
        // A store that has already stopped handing out room refuses the next request with its own
        // fault, and that is the one a caller needs: the gate answers for the debt, not over it.
        return store != null && store.halted() ? "" : "pending-dispositions";
    }

    /** Whether this controller would take a request for a new line right now. */
    public boolean acceptingNewWork() {
        return dispositionGateReason().isEmpty();
    }


    public long dispositionGateRefusals() {
        return dispositionGateRefusals;
    }
}