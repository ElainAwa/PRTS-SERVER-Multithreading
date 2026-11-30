/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

/**
 * The saved position of one original entity update at a synchronous cut. The prefix pass stores the
 * operand values the cut needs and stops; a later pass runs the cut decision and the saved suffix
 * exactly once. The state machine is independent of any game type so it can be checked without a
 * world; only the owner thread that bound it mutates it. It is internal to the owner package.
 */
final class NativeAirFrame {

    /** The position of one saved update. */
    enum State {
        /** The original prefix is running; the cut has not been reached. */
        PREFIX,
        /** The prefix reached the cut and the suffix is saved for a later pass. */
        SUSPENDED,
        /** The resume pass is running the decision and the saved suffix. */
        RESUMING,
        /** The resume pass ended, successfully or with a recorded failure. */
        DONE
    }

    private final Object owner;
    private final Runnable continuation;
    private State state = State.PREFIX;
    private int consume;
    private int refill;
    private Throwable failure;

    NativeAirFrame(Object owner, Runnable continuation) {
        if (owner == null) {
            throw new IllegalArgumentException("owner");
        }
        if (continuation == null) {
            throw new IllegalArgumentException("continuation");
        }
        this.owner = owner;
        this.continuation = continuation;
    }

    Object owner() {
        return owner;
    }

    State state() {
        return state;
    }

    int consume() {
        return consume;
    }

    int refill() {
        return refill;
    }

    Throwable failure() {
        return failure;
    }

    /** Whether the prefix stopped at the cut and the saved suffix still has to run. */
    boolean suspended() {
        return state == State.SUSPENDED;
    }

    /** Whether the saved suffix has already run or failed. */
    boolean done() {
        return state == State.DONE;
    }

    /**
     * Saves the two operand values and stops the prefix. A position that is not still in its prefix
     * pass is refused, so one cut can suspend at most once.
     *
     * @return whether this call suspended the position
     */
    boolean suspend(int consume, int refill) {
        if (state != State.PREFIX) {
            return false;
        }
        this.consume = consume;
        this.refill = refill;
        this.state = State.SUSPENDED;
        return true;
    }

    /**
     * Runs the cut decision and then the saved suffix exactly once on the owning thread. A decision
     * that throws stops before the suffix, keeps the throwable and closes the position as failed.
     *
     * @return whether both the decision and the saved suffix ran
     */
    boolean resume(Runnable decision) {
        if (state != State.SUSPENDED) {
            return false;
        }
        if (decision == null) {
            throw new IllegalArgumentException("decision");
        }
        state = State.RESUMING;
        try {
            decision.run();
            continuation.run();
            state = State.DONE;
            return true;
        } catch (Throwable thrown) {
            failure = thrown;
            state = State.DONE;
            return false;
        }
    }
}
