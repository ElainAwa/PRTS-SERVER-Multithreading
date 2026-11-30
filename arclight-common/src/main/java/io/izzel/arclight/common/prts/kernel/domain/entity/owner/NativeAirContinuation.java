/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;

/**
 * The resumable position of the original air update inside {@code LivingEntity.baseTick}. The
 * transformed host saves the two operand values at the {@code CommonHooks.onLivingBreathe} call and
 * returns without running the original suffix; the owner driver later runs the real air decision and
 * the saved suffix plus the caller successors exactly once. Only the owner thread reads or writes the
 * bound position; it is handed to the driver as an object reference, never shared through a thread
 * local across threads.
 */
public final class NativeAirContinuation {

    /**
     * The original {@code LivingEntity.baseTick} region after the air call, moved out of the host.
     * Entry zero is the normal post-air continuation; deeper entries are the original branches that
     * skip the air section, so the moved region keeps every pre-air jump target.
     */
    public interface BaseTickStage {

        /** Runs the original post-air base tick region from the given branch entry. */
        void prts$baseTickAirSuffix(int entry);
    }

    /** The original {@code Entity.tick} region after the base tick call, moved out of the host. */
    public interface EntityTickStage {

        /** Runs the original entity tick region that follows its base tick call. */
        void prts$entityTickAfterBaseTick();
    }

    /** The original {@code LivingEntity.tick} region after {@code Entity.tick}, moved out. */
    public interface LivingTickStage {

        /** Runs the original living tick region that follows the entity tick call. */
        void prts$livingTickAfterSuper();
    }

    private static final ThreadLocal<NativeAirFrame> BOUND = new ThreadLocal<>();

    private NativeAirContinuation() {
    }

    /** Binds one row's resumable air position for the prefix pass on this thread. */
    static NativeAirFrame bind(LivingEntity entity, Runnable continuation) {
        return bindKey(entity, continuation);
    }

    /** The owner-agnostic bind used by {@link #bind} and by the thread-local restore checks. */
    static NativeAirFrame bindKey(Object owner, Runnable continuation) {
        if (BOUND.get() != null) {
            throw new IllegalStateException("a resumable air position is already bound");
        }
        NativeAirFrame frame = new NativeAirFrame(owner, continuation);
        BOUND.set(frame);
        return frame;
    }

    /** The position bound on this thread, or null; a driver restores it across a nested resume. */
    static NativeAirFrame bound() {
        return BOUND.get();
    }

    /** Ends the prefix binding; the returned position may still be resumed on the same thread. */
    static void unbind(NativeAirFrame frame) {
        if (BOUND.get() == frame) {
            BOUND.remove();
        }
    }

    /**
     * The air-call entry the transformed {@code LivingEntity.baseTick} calls. Without a bound
     * position that belongs to this entity it runs the original host call inline and returns false;
     * with one it saves the operand values, stops the prefix and returns true so the host returns
     * without its original suffix.
     */
    public static boolean breathe(LivingEntity entity, int consume, int refill) {
        NativeAirFrame frame = BOUND.get();
        if (frame == null || frame.owner() != entity) {
            CommonHooks.onLivingBreathe(entity, consume, refill);
            return false;
        }
        return frame.suspend(consume, refill);
    }

    /** Whether the caller must return without running its original post-super region. The entity
     * tick guard runs on {@code Entity.tick}, which any entity type passes through, so the owner is
     * compared as an {@link Entity}; only the bound row's own object matches. */
    public static boolean suspended(Entity entity) {
        NativeAirFrame frame = BOUND.get();
        return frame != null && frame.owner() == entity && frame.suspended();
    }

    /** Whether the given position still owes its saved suffix. */
    static boolean isSuspended(NativeAirFrame frame) {
        return frame != null && frame.suspended();
    }

    /**
     * Runs the real air decision and the saved suffix on the owner thread, exactly once. The caller
     * supplies the decision so the production path can fire the real host event with the saved
     * operand values while a test can supply a probe.
     *
     * @return whether both the decision and the saved suffix ran
     */
    public static boolean resume(NativeAirFrame frame, Runnable decision) {        if (!isSuspended(frame)) {
            return false;
        }
        NativeAirFrame previous = BOUND.get();
        BOUND.set(frame);
        try {
            return frame.resume(decision);
        } finally {
            // A nested resume (a real host callback that re-enters) must restore the outer position
            // instead of clearing a scope that belongs to another pass on the same owner thread.
            if (previous == null) {
                BOUND.remove();
            } else {
                BOUND.set(previous);
            }
        }
    }

    /** The failure the resume recorded, or null. */
    public static Throwable failure(NativeAirFrame frame) {
        return frame == null ? null : frame.failure();
    }
}
