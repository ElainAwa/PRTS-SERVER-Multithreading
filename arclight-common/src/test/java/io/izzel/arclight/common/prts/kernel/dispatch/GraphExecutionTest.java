/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.CompletionException;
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
                assertSame(initial, exec.future());
            }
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
