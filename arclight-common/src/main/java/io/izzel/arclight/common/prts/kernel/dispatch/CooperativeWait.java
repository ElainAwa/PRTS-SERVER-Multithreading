/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * Single cooperative wait and host-pump primitive shared by every parallel wave and DAG barrier.
 * Keeps the primary server thread or world-owner worker servicing read demands, host callbacks,
 * and optional work stealing while awaiting asynchronous completion, preventing AB-BA deadlocks
 * without duplicating park loops across domains.
 */
public final class CooperativeWait {

    private static final long INITIAL_PARK_NANOS = 25_000L;
    private static final long MAX_PARK_NANOS = 125_000L;
    private static final int SPIN_BEFORE_PARK = 64;
    private static final int PUMPS_BEFORE_STEAL = 8;

    private static volatile BooleanSupplier hostPump;
    private static volatile BooleanSupplier workerPump;
    private static volatile BooleanSupplier primaryThreadProbe;
    private static volatile Runnable waveDeferralEnter;
    private static volatile Runnable waveDeferralExit;

    private CooperativeWait() {
    }

    /** Installs the host-side cooperative pump invoked while the primary server thread waits. */
    public static void installHostPump(BooleanSupplier pump) {
        hostPump = pump;
    }

    /** Installs the worker-side pump invoked while a world-owner worker awaits nested work. */
    public static void installWorkerPump(BooleanSupplier pump) {
        workerPump = pump;
    }

    /** Installs the primary-thread predicate used to distinguish host waits from worker waits. */
    public static void installPrimaryThreadProbe(BooleanSupplier probe) {
        primaryThreadProbe = probe;
    }

    /** Installs optional wave-level lifecycle deferral hooks entered across parallel waits. */
    public static void installWaveDeferralHooks(Runnable enter, Runnable exit) {
        waveDeferralEnter = enter;
        waveDeferralExit = exit;
    }

    /** Enters wave-level lifecycle deferral when installed; returns true if exit must be paired. */
    public static boolean enterWaveDeferral() {
        Runnable enter = waveDeferralEnter;
        if (enter == null) {
            return false;
        }
        enter.run();
        return true;
    }

    /** Exits wave-level lifecycle deferral paired with {@link #enterWaveDeferral()}. */
    public static void exitWaveDeferral() {
        Runnable exit = waveDeferralExit;
        if (exit != null) {
            exit.run();
        }
    }

    /** Services one cooperative pump iteration appropriate for the calling thread. */
    public static boolean pumpOnce() {
        BooleanSupplier pump = isPrimaryHostThread() ? hostPump : workerPump;
        return pump != null && pump.getAsBoolean();
    }

    /** Returns true when the calling thread is the primary server thread. */
    public static boolean isPrimaryHostThread() {
        if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread) {
            return false;
        }
        BooleanSupplier probe = primaryThreadProbe;
        if (probe != null) {
            try {
                return probe.getAsBoolean();
            } catch (Throwable ignored) {
                return true;
            }
        }
        return true;
    }

    /** Awaits {@code future} cooperatively, propagating any completion failure. */
    public static void awaitFuture(CompletableFuture<?> future) {
        awaitFuture(future, true, false, null, 0L, 0L);
    }

    /** Awaits {@code future} cooperatively with optional failure propagation, deferral, and stealing. */
    public static void awaitFuture(CompletableFuture<?> future, boolean propagateFailure,
                                   boolean deferLifecycle, BooleanSupplier stealWork) {
        awaitFuture(future, propagateFailure, deferLifecycle, stealWork, 0L, 0L);
    }

    /** Awaits {@code future} cooperatively with optional steal yield and cooldown pacing. */
    public static void awaitFuture(CompletableFuture<?> future, boolean propagateFailure,
                                   boolean deferLifecycle, BooleanSupplier stealWork,
                                   long stealYieldNanos, long stealCooldownNanos) {
        if (future == null) {
            return;
        }
        if (future.isDone()) {
            if (propagateFailure) {
                future.join();
            }
            return;
        }
        Thread waiter = Thread.currentThread();
        future.whenComplete((ignored, err) -> LockSupport.unpark(waiter));
        awaitCondition(future::isDone, stealWork, deferLifecycle, stealYieldNanos, stealCooldownNanos);
        if (propagateFailure) {
            future.join();
        }
    }

    /** Awaits every future in {@code futures} cooperatively while pumping host/worker demands. */
    public static void joinAll(List<? extends CompletableFuture<?>> futures) {
        if (futures == null || futures.isEmpty()) {
            return;
        }
        Throwable failure = null;
        for (CompletableFuture<?> future : futures) {
            try {
                awaitFuture(future, true, false, null, 0L, 0L);
            } catch (RuntimeException | Error ex) {
                if (failure == null) {
                    failure = ex;
                }
            }
        }
        rethrow(failure);
    }

    private static void rethrow(Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException ex) {
            throw ex;
        }
    }

    /** Awaits {@code done} cooperatively until it returns true, pumping host/worker demands and
     * optionally stealing work while bounding park latency. */
    public static void awaitCondition(BooleanSupplier done, BooleanSupplier stealWork,
                                      boolean deferLifecycle) {
        awaitCondition(done, stealWork, deferLifecycle, 0L, 0L);
    }

    /** Awaits {@code done} cooperatively with optional steal yield and cooldown intervals. */
    public static void awaitCondition(BooleanSupplier done, BooleanSupplier stealWork,
                                      boolean deferLifecycle, long stealYieldNanos,
                                      long stealCooldownNanos) {
        if (done.getAsBoolean()) {
            return;
        }
        // A failed support callback must not release a barrier while workers can still write.
        Throwable failure = null;
        boolean deferred = false;
        if (deferLifecycle) {
            try {
                deferred = enterWaveDeferral();
            } catch (RuntimeException | Error ex) {
                failure = ex;
            }
        }
        try {
            boolean primary = isPrimaryHostThread();
            BooleanSupplier pump = primary ? hostPump : workerPump;
            long stealAfter = (stealWork != null && stealYieldNanos > 0L)
                ? System.nanoTime() + stealYieldNanos : 0L;
            int spins = 0;
            int busyPumps = 0;
            long parkNanos = INITIAL_PARK_NANOS;
            while (!done.getAsBoolean()) {
                boolean served = false;
                try {
                    served = pump != null && pump.getAsBoolean();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) {
                        failure = ex;
                    }
                }
                if (done.getAsBoolean()) {
                    break;
                }
                if (served) {
                    spins = 0;
                    parkNanos = INITIAL_PARK_NANOS;
                    // Sustained read traffic must also let the host advance deferred lane work.
                    if (stealWork == null || ++busyPumps < PUMPS_BEFORE_STEAL) {
                        Thread.onSpinWait();
                        continue;
                    }
                }
                busyPumps = 0;
                if (stealWork != null && (stealAfter == 0L || System.nanoTime() >= stealAfter)) {
                    boolean stolen = false;
                    try {
                        stolen = stealWork.getAsBoolean();
                    } catch (RuntimeException | Error ex) {
                        if (failure == null) {
                            failure = ex;
                        }
                    }
                    if (stolen) {
                        if (stealCooldownNanos > 0L) {
                            stealAfter = System.nanoTime() + stealCooldownNanos;
                        }
                        spins = 0;
                        parkNanos = INITIAL_PARK_NANOS;
                        continue;
                    }
                }
                if (done.getAsBoolean()) {
                    break;
                }
                if (served || ++spins < SPIN_BEFORE_PARK) {
                    Thread.onSpinWait();
                } else {
                    LockSupport.parkNanos(parkNanos);
                    if (parkNanos < MAX_PARK_NANOS) {
                        parkNanos = Math.min(MAX_PARK_NANOS, parkNanos << 1);
                    }
                }
            }
            if (pump != null) {
                try {
                    pump.getAsBoolean();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) {
                        failure = ex;
                    }
                }
            }
        } finally {
            if (deferred) {
                try {
                    exitWaveDeferral();
                } catch (RuntimeException | Error ex) {
                    if (failure == null) {
                        failure = ex;
                    }
                }
            }
        }
        rethrow(failure);
    }
}
