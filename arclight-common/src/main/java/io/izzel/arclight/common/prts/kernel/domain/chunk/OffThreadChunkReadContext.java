/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk;

import java.util.ArrayList;
import java.util.List;

/** Thread-local recorder used while decoding persisted chunk NBT off the server main thread so
 * non-thread-safe side effects (POI consistency, light queuing, attachments, and NeoForge load
 * events) are captured in exact encounter order and replayed on the main thread. */
public final class OffThreadChunkReadContext {

    private static final ThreadLocal<List<Runnable>> ACTIVE_DEFERRED = new ThreadLocal<>();

    private OffThreadChunkReadContext() {
    }

    public static Scope enter() {
        List<Runnable> previous = ACTIVE_DEFERRED.get();
        List<Runnable> queue = new ArrayList<>(16);
        ACTIVE_DEFERRED.set(queue);
        return new Scope(previous, queue);
    }

    public static boolean active() {
        return ACTIVE_DEFERRED.get() != null;
    }

    public static boolean defer(Runnable action) {
        List<Runnable> queue = ACTIVE_DEFERRED.get();
        if (queue == null) {
            return false;
        }
        queue.add(action);
        return true;
    }

    /** Ordered list of deferred side effects to replay on the server main thread. */
    public static final class DeferredReplay {
        private final List<Runnable> actions;

        DeferredReplay(List<Runnable> actions) {
            this.actions = actions;
        }

        public void runAll() {
            for (int i = 0, n = this.actions.size(); i < n; i++) {
                this.actions.get(i).run();
            }
        }

        public int size() {
            return this.actions.size();
        }
    }

    /** Auto-closing thread-local guard for a single off-thread chunk decode. */
    public static final class Scope implements AutoCloseable {
        private final List<Runnable> previous;
        private final List<Runnable> queue;
        private boolean closed;

        Scope(List<Runnable> previous, List<Runnable> queue) {
            this.previous = previous;
            this.queue = queue;
        }

        /** Closes the scope and returns the recorded actions for main-thread replay. */
        public DeferredReplay detach() {
            this.close();
            return new DeferredReplay(this.queue);
        }

        @Override
        public void close() {
            if (this.closed) {
                return;
            }
            this.closed = true;
            if (this.previous == null) {
                ACTIVE_DEFERRED.remove();
            } else {
                ACTIVE_DEFERRED.set(this.previous);
            }
        }
    }
}
