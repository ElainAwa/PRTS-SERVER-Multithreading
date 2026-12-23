/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;

/** Marks the thread that is running one opt-in parallel owner body. Only the shared-state guards
 * read it; the default host path never sets it, so every guard stays on its historical branch. */
public final class OwnerBodyMarker {

    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
    private static final java.util.concurrent.atomic.AtomicInteger NON_WORKER_ACTIVE =
        new java.util.concurrent.atomic.AtomicInteger();

    private OwnerBodyMarker() {
    }

    public static void enter() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            if (++wt.ownerBodyDepth == 1) {
                wt.ownerBodyActive = true;
            }
            return;
        }
        int[] box = DEPTH.get();
        if (++box[0] == 1) {
            NON_WORKER_ACTIVE.incrementAndGet();
        }
    }

    public static void exit() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            if (wt.ownerBodyDepth > 0 && --wt.ownerBodyDepth == 0) {
                wt.ownerBodyActive = false;
            }
            return;
        }
        int[] box = DEPTH.get();
        if (box[0] > 0 && --box[0] == 0) {
            DEPTH.remove();
            NON_WORKER_ACTIVE.decrementAndGet();
        }
    }

    public static boolean active() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
            return wt.ownerBodyActive;
        }
        return NON_WORKER_ACTIVE.get() != 0 && DEPTH.get()[0] > 0;
    }
}
