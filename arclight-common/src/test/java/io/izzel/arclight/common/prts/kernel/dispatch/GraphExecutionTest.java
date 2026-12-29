/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class GraphExecutionTest {
    private static FlatDagScheduler.Graph chain(int... gates) {
        return FlatDagScheduler.Graph.buildWithGates(3, new int[]{0, 1}, new int[]{1, 2}, 2, gates);
    }

    @Test
    void completionSignalIncludesHookAndFailureForEarlyAndLateObservers() {
        var error = new IllegalStateException("hook");
        for (boolean early : new boolean[]{true, false}) {
            var exec = FlatDagScheduler.launchAsync(null, chain(0), node -> {}, null, 1, null,
                () -> { throw error; });
            var initial = early ? exec.future() : null;
            if (early) {
                assertFalse(initial.isDone());
            }
            exec.releaseGate(0);
            assertSame(error, assertThrows(IllegalStateException.class, () -> exec.await(false, true)));
            assertTrue(exec.future().isDone());
            assertSame(error, assertThrows(CompletionException.class, exec.future()::join).getCause());
            if (early) {
                assertNotSame(initial, exec.future());
                assertSame(error, assertThrows(CompletionException.class, initial::join).getCause());
            }
        }
    }

    @Test
    void observingTheGraphDoesNotGrantCancellationOfOtherObservers() {
        var exec = FlatDagScheduler.launchAsync(null, chain(0), node -> {});
        var observer = exec.future();
        assertTrue(exec.future().cancel(false));
        assertFalse(observer.isDone());
        assertFalse(exec.future().isDone());
        exec.releaseGate(0);
        exec.await(false, true);
        observer.join();
    }

    @Test
    void lastDroppedDrainerReleasesCancelledSuccessorsWithoutAHostWait() throws Exception {
        WorkerPool pool = WorkerPool.open(new WorkerPool.Spec(1, "shutdown-graph-", 5, 4, 1),
            0, new DispatchReadings(), null);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> {
                started.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            var exec = FlatDagScheduler.launchAsync(pool, chain(2), node -> ran.incrementAndGet());
            var observer = exec.future();
            assertEquals(1, pool.shutdown(true, false, 1).queuedDropped());
            assertTrue(exec.isDone());
            assertTrue(observer.isCompletedExceptionally());
            assertThrows(CancellationException.class, () -> exec.await(false, false));
            assertEquals(0, ran.get());
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void cancellationReleasesEveryGateEvenWithOnlyAPartialList() {
        var graph = chain(0, 1);
        for (int[] ids : new int[][]{null, new int[0], {0}, {1, 1}}) {
            var exec = FlatDagScheduler.launchAsync(null, graph, node -> fail());
            exec.cancelUnstartedAndReleaseGates(ids);
            for (int step = 0; step < 3; step++) {
                exec.tryStealOne();
            }
            assertTrue(exec.isDone());
            exec.await(false, false);
        }
        assertThrows(IllegalArgumentException.class, () ->
            FlatDagScheduler.execute(null, graph, node -> fail(), false, false));
    }

    @Test
    void failingGateCannotStrandItsSuccessorsOrRunALateCallback() {
        var fault = new IllegalStateException("gate");
        AtomicReference<Runnable> late = new AtomicReference<>();
        AtomicInteger executed = new AtomicInteger();
        var exec = FlatDagScheduler.launchAsync(null, chain(2), node -> executed.incrementAndGet(),
            new FlatDagScheduler.LaneGate() {
                public boolean isGatedNode(int node) {
                    return node == 1;
                }

                public boolean tryGate(WorkerPool pool, int node, Runnable body) {
                    late.set(body);
                    throw fault;
                }
            }, 1);
        assertTrue(exec.tryStealOne());
        for (int i = 0; i < 3; i++) {
            exec.tryStealOne();
        }
        assertTrue(exec.isDone());
        assertSame(fault, assertThrows(IllegalStateException.class, () -> exec.await(false, true)));
        late.get().run();
        assertEquals(1, executed.get());
    }

    @Test
    void rejectingGateThatThrowsDuringClassificationCancelsRoots() {
        var fault = new IllegalArgumentException("classify");
        FlatDagScheduler.LaneGate gate = new FlatDagScheduler.LaneGate() {
            public boolean isGatedNode(int node) {
                throw fault;
            }

            public boolean tryGate(WorkerPool pool, int node, Runnable body) {
                throw new AssertionError();
            }
        };
        var exec = FlatDagScheduler.launchAsync(null, chain(), node -> fail(), gate, 1);
        assertSame(fault, assertThrows(IllegalArgumentException.class, () -> exec.await(false, true)));
        assertTrue(exec.isDone());
    }
}
