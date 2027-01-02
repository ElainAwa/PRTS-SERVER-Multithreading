/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.mod.util.ArclightCaptures;
import io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CompletionException;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/** The host decision channel for plugin events an owner worker raises: the worker queues the event
 * and parks, the parked host dispatches it on its own thread and hands the mutated event back. Only
 * events that need the host thread take this path; the worker never dispatches a plugin event itself. */
public final class OwnerHostEventDispatch {

    private record Request(Event event, Thread waiter, CompletableFuture<Void> future,
                           ArclightCaptures.CaptureFrame captureFrame) {
    }

    private record Call(Supplier<Object> action, Thread waiter, CompletableFuture<Object> future,
                        ArclightCaptures.CaptureFrame captureFrame) {
    }

    private static final ConcurrentLinkedQueue<Request> REQUESTS = new ConcurrentLinkedQueue<>();
    private static final ConcurrentLinkedQueue<Call> CALLS = new ConcurrentLinkedQueue<>();
    private static final ThreadLocal<Boolean> ON_HOST = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile Thread hostThread;

    private OwnerHostEventDispatch() {
    }

    /** Binds the server's primary tick thread so calls already on the host never park on themselves. */
    public static void bindHostThread(Thread thread) {
        hostThread = thread;
    }

    /** Returns true once the primary tick thread is bound and ready to relay worker Bukkit events. */
    public static boolean hasBoundHostThread() {
        return hostThread != null;
    }

    static boolean isPrimaryHostThread() {
        Thread host = hostThread;
        return host != null && Thread.currentThread() == host;
    }

    /** Whether this worker event should be handed to the host instead of dispatched locally. */
    public static boolean active() {
        return OwnerUnitPermit.eventShape() && !ON_HOST.get() && !isPrimaryHostThread();
    }

    /** Queues one event for the parked host and waits for its dispatch. */
    public static void dispatch(Event event) {
        // A read node has no host frame to dispatch on and the wave does not pump: refusing here is
        // the difference between a refused row and a server thread waiting for itself.
        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.fence(
            io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.Refusal.EVENT);
        io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope sectionScope =
            io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.current();
        if (sectionScope != null && sectionScope.isSectionScoped()) {
            throw sectionScope.failClosedSectionEscape(null);
        }
        if (ON_HOST.get() || isPrimaryHostThread()) {
            Bukkit.getPluginManager().callEvent(event);
            return;
        }
        Request request = new Request(event, Thread.currentThread(), new CompletableFuture<>(),
            ArclightCaptures.currentWorkerFrameOrNull());
        REQUESTS.add(request);
        wakeHost();
        StageCounters.note("ownerHostEvent");
        try {
            awaitWorkerFuture(request.future());
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("owner host event dispatch failed", cause);
        }
    }

    /** Runs one post/publish step on the host thread for a batch stage that already executed its
     * body: outside the host thread the step is queued on the same channel and the worker parks; on
     * the host it runs inline. */
    public static void postOnHost(Runnable action) {
        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.fence(
            io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.Refusal
                .HOST_CALLBACK);
        io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope sectionScope =
            io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.current();
        if (sectionScope != null && sectionScope.isSectionScoped()) {
            throw sectionScope.failClosedSectionEscape(null);
        }
        if (ON_HOST.get() || io.izzel.arclight.common.mod.server.ArclightServer
            .isPrimaryThread()) {
            action.run();
            return;
        }
        Call call = new Call(() -> {
            action.run();
            return null;
        }, Thread.currentThread(), new CompletableFuture<>(),
            ArclightCaptures.currentWorkerFrameOrNull());
        CALLS.add(call);
        wakeHost();
        try {
            awaitWorkerFuture(call.future());
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("owner host post failed", cause);
        }
    }

    /** Runs one bounded host action on behalf of an admitted owner worker and hands its answer back:
     * used where the original factory build and the original dispatch must happen on the same thread
     * (for example an event whose construction captures the dispatching thread's shape). The action
     * is queued on the same host channel; the worker never runs it itself. Outside an owner unit the
     * action runs inline, so the default path is unchanged. */
    @SuppressWarnings("unchecked")
    public static <T> T callOnHost(Supplier<T> action) {
        io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.fence(
            io.izzel.arclight.common.prts.kernel.domain.entity.nativeexec.NativeReadGuard.Refusal
                .HOST_CALLBACK);
        io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope sectionScope =
            io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope.current();
        if (sectionScope != null && sectionScope.isSectionScoped()) {
            throw sectionScope.failClosedSectionEscape(null);
        }
        if (!OwnerUnitPermit.eventShape() || ON_HOST.get() || isPrimaryHostThread()) {
            return action.get();
        }
        Call call = new Call((Supplier<Object>) action, Thread.currentThread(), new CompletableFuture<>(),
            ArclightCaptures.currentWorkerFrameOrNull());
        CALLS.add(call);
        wakeHost();
        try {
            return (T) awaitWorkerFuture(call.future());
        } catch (CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("owner host action failed", cause);
        }
    }

    /** Dispatches every queued event on the calling (host) thread; one failing event does not hide
     * the others and the original throwable travels back to its worker. */
    public static void service() {
        if (hostThread == null) {
            hostThread = Thread.currentThread();
        }
        if (REQUESTS.isEmpty() && CALLS.isEmpty()) {
            return;
        }
        Boolean previous = ON_HOST.get();
        Request request;
        while ((request = REQUESTS.poll()) != null) {
            ON_HOST.set(Boolean.TRUE);
            ArclightCaptures.CaptureFrame prevFrame = ArclightCaptures.borrowFrame(request.captureFrame());
            try {
                Bukkit.getPluginManager().callEvent(request.event());
                request.future().complete(null);
            } catch (Throwable failure) {
                request.future().completeExceptionally(failure);
            } finally {
                ArclightCaptures.restoreFrame(prevFrame);
                unparkWaiter(request.waiter());
            }
        }
        Call call;
        while ((call = CALLS.poll()) != null) {
            ON_HOST.set(Boolean.TRUE);
            ArclightCaptures.CaptureFrame prevFrame = ArclightCaptures.borrowFrame(call.captureFrame());
            try {
                call.future().complete(call.action().get());
            } catch (Throwable failure) {
                call.future().completeExceptionally(failure);
            } finally {
                ArclightCaptures.restoreFrame(prevFrame);
                unparkWaiter(call.waiter());
            }
        }
        // A nested service (called from inside a host call) must restore the outer host scope, not
        // clear it; only a top-level service that entered with no scope clears it.
        if (previous != null && previous) {
            ON_HOST.set(Boolean.TRUE);
        } else {
            ON_HOST.remove();
        }
    }

    static void enqueueCompletion(Runnable action) {
        CALLS.add(new Call(() -> {
            action.run();
            return null;
        }, null, new CompletableFuture<>(), null));
    }

    private static <T> T awaitWorkerFuture(CompletableFuture<T> future) {
        if (OwnerReadDemand.isThreadOwningAnyCache(Thread.currentThread())) {
            int spins = 0;
            while (!future.isDone()) {
                boolean served = OwnerReadDemand.serviceOwnedByCurrentThread();
                if (!future.isDone()) {
                    if (served) {
                        spins = 0;
                        Thread.onSpinWait();
                    } else if (++spins < 64) {
                        Thread.onSpinWait();
                    } else {
                        LockSupport.parkNanos(25_000L);
                    }
                }
            }
        }
        return future.join();
    }

    private static void unparkWaiter(Thread waiter) {
        if (waiter != null && waiter != Thread.currentThread()) {
            LockSupport.unpark(waiter);
        }
    }

    private static void wakeHost() {
        Thread host = hostThread;
        if (host != null && host != Thread.currentThread()) {
            LockSupport.unpark(host);
        }
    }

    public static boolean pending() {
        return !REQUESTS.isEmpty() || !CALLS.isEmpty();
    }
}