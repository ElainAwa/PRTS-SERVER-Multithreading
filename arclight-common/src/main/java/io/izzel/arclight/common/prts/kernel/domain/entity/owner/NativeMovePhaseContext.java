/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

/** The phase of one owner batch's split body. Owner: the Server thread only. The batch binds a
 * phase in a try/finally around each pass and unbinds it before the next pass; the read-wave worker
 * never reads this context, it only reads the frozen {@code NativeMoveRead} snapshot. There is no
 * cross-thread visibility contract because no other thread observes the field. */
public final class NativeMovePhaseContext {

    private static final ThreadLocal<Boolean> PHASE_A = new ThreadLocal<>();
    private static final ThreadLocal<Control> FROZEN = new ThreadLocal<>();
    private static final ThreadLocal<java.util.List<Runnable>> SUCCESSORS = new ThreadLocal<>();
    private static final ThreadLocal<Object> AI_ALLOWED = new ThreadLocal<>();
    private static final ThreadLocal<Object> AI_PENDING = new ThreadLocal<>();
    private static final ThreadLocal<Object> ACTOR = new ThreadLocal<>();

    /** The control inputs frozen at the end of phase A for one owner row. The record is held only
     * by the Server thread that runs the seat pump; the read-wave worker never observes it. */
    public record Control(float xxa, float zza, boolean jumping) {
    }

    private NativeMovePhaseContext() {
    }

    /** Binds the phase-A pass; the caller must unbind in a finally block on the same thread. */
    public static void beginPhaseA() {
        if (PHASE_A.get() != null) {
            throw new IllegalStateException("a native update cannot overwrite an active phase");
        }
        PHASE_A.set(Boolean.TRUE);
        SUCCESSORS.set(new java.util.ArrayList<>());
    }

    static void beginPhaseA(Object actor) {
        java.util.Objects.requireNonNull(actor, "actor");
        beginPhaseA();
        ACTOR.set(actor);
    }

    static boolean defer(Object actor, Runnable successor) {
        if (ACTOR.get() != null && ACTOR.get() != actor) {
            return false;
        }
        return defer(successor);
    }

    /** Binds the phase-B pass; the caller must unbind in a finally block on the same thread. */
    public static void beginPhaseB() {
        if (PHASE_A.get() != null && !Boolean.TRUE.equals(PHASE_A.get())) {
            throw new IllegalStateException("a native successor phase is already active");
        }
        PHASE_A.set(Boolean.FALSE);
    }

    /** Ends only the phase-A marker at the end of the prefix pass. The frozen control inputs must
     * survive until the phase-B entry restores them into the live entity; clearing them here would
     * make the whole checkpoint a no-op. */
    public static void endPhaseA() {
        PHASE_A.remove();
    }

    /** Removes both bindings after the phase-B seat has consumed the freeze. */
    public static void end() {
        PHASE_A.remove();
        FROZEN.remove();
        SUCCESSORS.remove();
        ACTOR.remove();
        AI_PENDING.remove();
        AI_ALLOWED.remove();
    }

    static void allowAi(Object actor) {
        AI_ALLOWED.set(actor);
    }

    static boolean deferAi(Object actor, Runnable step) {
        if (AI_ALLOWED.get() != actor || ACTOR.get() != actor || !inPhaseA()) {
            return false;
        }
        if (AI_PENDING.get() != null || !defer(step)) {
            throw new IllegalStateException("an actor already has a suspended AI invocation");
        }
        AI_PENDING.set(actor);
        return true;
    }

    static boolean aiPending(Object actor) {
        return AI_PENDING.get() == actor;
    }

    static boolean defer(Runnable successor) {
        if (!inPhaseA()) {
            return false;
        }
        var successors = SUCCESSORS.get();
        if (successors == null || successors.size() >= 16) {
            throw new IllegalStateException("the declared native continuation is exhausted");
        }
        successors.add(java.util.Objects.requireNonNull(successor, "successor"));
        return true;
    }

    static java.util.List<Runnable> takeSuccessors() {
        var successors = SUCCESSORS.get();
        SUCCESSORS.remove();
        return successors == null ? java.util.List.of() : java.util.List.copyOf(successors);
    }

    /** Whether the current thread is running a phase-A pass; unbound means no split batch. */
    public static boolean inPhaseA() {
        return Boolean.TRUE.equals(PHASE_A.get());
    }

    /** Freezes one row's phase-A-end control inputs on this Server thread only. */
    public static void freezeControl(float xxa, float zza, boolean jumping) {
        FROZEN.set(new Control(xxa, zza, jumping));
    }

    /** Returns and clears the frozen control inputs at the phase-B entry; null means this row was
     * not part of a frozen batch and must keep the host path unchanged. */
    public static Control restoreControl() {
        Control control = FROZEN.get();
        FROZEN.remove();
        return control;
    }

    /** Whether this seat still carries the phase-A freeze; diagnostic peek, does not consume. */
    public static boolean hasFrozenControl() {
        return FROZEN.get() != null;
    }

    /** Whether this thread is inside a split batch at all. */
    public static boolean bound() {
        return PHASE_A.get() != null;
    }
}