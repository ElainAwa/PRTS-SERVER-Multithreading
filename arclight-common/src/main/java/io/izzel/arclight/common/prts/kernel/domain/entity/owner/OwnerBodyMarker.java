/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;

/** Marks the thread that is running one opt-in parallel owner body. Only the shared-state guards
 * read it; the default host path never sets it, so every guard stays on its historical branch. */
public final class OwnerBodyMarker {

    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final java.util.concurrent.atomic.AtomicInteger NON_WORKER_ACTIVE =
        new java.util.concurrent.atomic.AtomicInteger();

    private OwnerBodyMarker() {
    }

    public static void enter() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.ownerBodyActive = true;
            return;
        }
        if (!Boolean.TRUE.equals(ACTIVE.get())) {
            ACTIVE.set(Boolean.TRUE);
            NON_WORKER_ACTIVE.incrementAndGet();
        }
    }

    public static void exit() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            wt.ownerBodyActive = false;
            return;
        }
        if (Boolean.TRUE.equals(ACTIVE.get())) {
            ACTIVE.remove();
            NON_WORKER_ACTIVE.decrementAndGet();
        }
    }

    public static boolean active() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return wt.ownerBodyActive;
        }
        return NON_WORKER_ACTIVE.get() != 0 && Boolean.TRUE.equals(ACTIVE.get());
    }
}
