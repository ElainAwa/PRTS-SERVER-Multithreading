/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import java.util.function.Supplier;

/** The seam a world write path hands a write to whoever watches write rights; no kernel type crosses it. */
public final class PrtsWorldWriteTaps {

    /** Marker implemented by controlled kernel flow signals (cross-island / cold-chunk deferral). */
    public interface ControlledSignal {
    }

    /** Recursively checks whether {@code thrown} wraps a controlled kernel deferral signal. */
    public static boolean isControlledSignal(Throwable thrown) {
        return isControlledSignal(thrown, 0);
    }

    private static boolean isControlledSignal(Throwable thrown, int depth) {
        if (thrown == null || depth > 8) {
            return false;
        }
        if (thrown instanceof ControlledSignal) {
            return true;
        }
        if (thrown instanceof net.minecraft.ReportedException re && re.getReport() != null) {
            Throwable reported = re.getReport().getException();
            if (reported != null && reported != thrown && isControlledSignal(reported, depth + 1)) {
                return true;
            }
        }
        Throwable cause = thrown.getCause();
        if (cause != null && cause != thrown && isControlledSignal(cause, depth + 1)) {
            return true;
        }
        Throwable[] suppressed = thrown.getSuppressed();
        if (suppressed != null) {
            for (Throwable s : suppressed) {
                if (s != null && s != thrown && isControlledSignal(s, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    public interface DeferredWrite {

        boolean apply();
    }

    public interface BlockWriteTap {

        int PASS = 0;

        int JUDGE = 1;

        /** @return {@link #PASS} or {@link #JUDGE} */
        int classifyBlockWrite(Object levelRef);

        /** @return {@link #PASS} or {@link #JUDGE} for a write whose block position can be named */
        int classifyBlockWrite(Object levelRef, int x, int y, int z);

        /** Judge a real chunk-section mutation; unlike the block form it never judges a claim. */
        default int classifySectionMutation(Object levelRef, int x, int y, int z) {
            return PASS;
        }

        /** @return true when the write may proceed now; false means it is applied later or refused */
        boolean admitBlockWrite(Object levelRef, String worldId, DeferredWrite deferred);

        /** The lazy form: the deferred write is materialized only when a routed write needs it. */
        default boolean admitBlockWriteLazy(Object levelRef, String worldId,
                                            Supplier<DeferredWrite> deferred) {
            return admitBlockWrite(levelRef, worldId, deferred == null ? null : deferred.get());
        }

        /** Reports the real result of an admitted write; a capture or failed call is not a landing. */
        default void completeBlockWrite(Object levelRef, int x, int y, int z, Object stateAfter,
                                        boolean applied) {
        }

        /** Reports an admitted write that left by an exception; its effect is unknown and retained. */
        default void abortBlockWrite(Object levelRef) {
        }

        /** Reports an admitted write interrupted by {@code cause}. */
        default void abortBlockWrite(Object levelRef, Throwable cause) {
            abortBlockWrite(levelRef);
        }

        default void noteDirectSectionMutation(Object sectionRef, long newRevision) {
        }
    }

    private static volatile BlockWriteTap blockWriteTap;

    private PrtsWorldWriteTaps() {
    }

    public static void install(BlockWriteTap tap) {
        blockWriteTap = tap;
    }

    public static boolean installed() {
        return blockWriteTap != null;
    }

    public static void noteDirectSectionMutation(Object sectionRef, long newRevision) {
        BlockWriteTap tap = blockWriteTap;
        if (tap != null) {
            tap.noteDirectSectionMutation(sectionRef, newRevision);
        }
    }

    /** Opens one decision; the handle carries the watcher and level, so a reload between the fast
     * question and the slow path cannot change which watcher judges or which level completes. */
    public static Decision beginBlockWrite(Object levelRef) {
        BlockWriteTap tap = blockWriteTap;
        int verdict = tap == null ? BlockWriteTap.PASS : tap.classifyBlockWrite(levelRef);
        return new Decision(tap, levelRef, verdict);
    }

    /** Opens one decision for a write made at a known block position. */
    public static Decision beginBlockWrite(Object levelRef, int x, int y, int z) {
        BlockWriteTap tap = blockWriteTap;
        int verdict = tap == null ? BlockWriteTap.PASS : tap.classifyBlockWrite(levelRef, x, y, z);
        return new Decision(tap, levelRef, verdict);
    }

    /** Opens a section-mutation frame that never re-judges the enclosing Level frame's claim. */
    public static Decision beginSectionMutation(Object levelRef, int x, int y, int z) {
        BlockWriteTap tap = blockWriteTap;
        int verdict = tap == null ? BlockWriteTap.PASS : tap.classifySectionMutation(levelRef, x, y, z);
        return new Decision(tap, levelRef, verdict);
    }

    /** One write's judgement and its exact completion. The call holds its own handle, so nested
     * writes close their own frame in LIFO order; a write that was never admitted reports nothing. */
    public static final class Decision {

        private final BlockWriteTap tap;
        private final Object levelRef;
        private final int verdict;
        private boolean admitted;

        private Decision(BlockWriteTap watcher, Object judgedLevel, int verdict) {
            this.tap = watcher;
            this.levelRef = judgedLevel;
            this.verdict = verdict;
        }

        public boolean judge() {
            return verdict != BlockWriteTap.PASS;
        }

        public boolean admit(Object ignoredLevel, String worldId, DeferredWrite deferred) {
            if (tap == null) {
                return true;
            }
            boolean proceed = tap.admitBlockWrite(levelRef, worldId, deferred);
            admitted |= proceed;
            return proceed;
        }

        public boolean admitLazy(Object ignoredLevel, String worldId,
                                 Supplier<DeferredWrite> deferred) {
            if (tap == null) {
                return true;
            }
            boolean proceed = tap.admitBlockWriteLazy(levelRef, worldId, deferred);
            admitted |= proceed;
            return proceed;
        }

        /** Reports an admitted write that returned normally; a non-admitted frame is ignored. The
         * frame is closed whether or not the report throws, so a later abort of this call can never
         * act on a frame that belongs to another call. */
        public void complete(Object ignoredLevel, int x, int y, int z, Object stateAfter,
                             boolean applied) {
            if (!admitted || tap == null) {
                return;
            }
            try {
                tap.completeBlockWrite(levelRef, x, y, z, stateAfter, applied);
            } finally {
                admitted = false;
            }
        }

        /** Reports an admitted write that left by an exception; a non-admitted frame is ignored. */
        public void abort(Object ignoredLevel) {
            if (!admitted || tap == null) {
                return;
            }
            try {
                tap.abortBlockWrite(levelRef);
            } finally {
                admitted = false;
            }
        }

        /** Reports an admitted write interrupted by {@code cause}. */
        public void abort(Object ignoredLevel, Throwable cause) {
            if (!admitted || tap == null) {
                return;
            }
            try {
                tap.abortBlockWrite(levelRef, cause);
            } finally {
                admitted = false;
            }
        }
    }
}
