/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;

/** Deterministic off-thread routing policy for unified ServerLevel notification bus deferral. */
public final class PrtsNotificationBusPolicy {

    /** Routing verdict for one ServerLevel notification call. */
    public enum Route {
        SYNTHETIC_CANCEL,
        TICK_SCOPE,
        BE_SCOPE,
        MOD_SCOPE,
        OWNER_SIDE_EFFECTS,
        WORKER_FALLBACK_HOST,
        PASS_THROUGH
    }

    private PrtsNotificationBusPolicy() {
    }

    /** Returns true iff the calling thread belongs to a PRTS worker pool. */
    public static boolean isPrtsWorkerThread() {
        return Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread;
    }

    /** Returns true only when parallel mode is enabled and a PRTS worker runs off the server thread. */
    public static boolean shouldFallbackWorkerToHost(
        boolean parallelFastEnabled, boolean isPrtsWorkerThread, boolean isServerThread) {
        return parallelFastEnabled && isPrtsWorkerThread && !isServerThread;
    }

    /** Resolves notification deferral priority without intercepting default-off or third-party threads. */
    public static Route classify(
        boolean isActualLevel,
        boolean tickScopeActive,
        boolean beScopeActive,
        boolean modScopeActive,
        boolean ownerSideEffectsActive,
        boolean parallelFastEnabled,
        boolean isPrtsWorkerThread,
        boolean isServerThread
    ) {
        if (!isActualLevel) {
            return Route.SYNTHETIC_CANCEL;
        }
        if (tickScopeActive) {
            return Route.TICK_SCOPE;
        }
        if (beScopeActive) {
            return Route.BE_SCOPE;
        }
        if (modScopeActive) {
            return Route.MOD_SCOPE;
        }
        if (ownerSideEffectsActive) {
            return Route.OWNER_SIDE_EFFECTS;
        }
        if (shouldFallbackWorkerToHost(parallelFastEnabled, isPrtsWorkerThread, isServerThread)) {
            return Route.WORKER_FALLBACK_HOST;
        }
        return Route.PASS_THROUGH;
    }
}
