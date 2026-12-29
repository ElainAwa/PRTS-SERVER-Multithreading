/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModLaneCoordinator;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** Counts accepted work at capacity. No scheduling or latency assertion depends on wall time. */
public final class MixedDispatchChecks {
    private static final int N = 4096;

    private static WorkerPool open(int width, int cap) {
        return WorkerPool.open(new WorkerPool.Spec(width, "mixed-check-", 5, cap, 1),
            0, new DispatchReadings(), new ArenaLedger());
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void await(CountDownLatch latch) {
        try {
            check(latch.await(10, TimeUnit.SECONDS), "timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static void close(WorkerPool pool) {
        var result = pool.shutdown(true, true, 5000);
        check(result.terminated() && result.remainingInFlight() == 0 && result.queuedDropped() == 0,
            "leaked admission " + result);
    }

    private static FlatDagScheduler.Graph graph(boolean chain) {
        int[] from = new int[N - 1], to = new int[N - 1];
        for (int i = 0; i < N - 1; i++) {
            from[i] = i;
            to[i] = i + 1;
        }
        return FlatDagScheduler.Graph.build(N, from, to, chain ? N - 1 : 0);
    }

    private static void inbox() throws Exception {
        var pool = open(1, N + 2);
        var start = new CountDownLatch(1);
        try {
            var occupied = new CountDownLatch(1);
            check(pool.submitFast(() -> { occupied.countDown(); await(start); }), "occupy");
            await(occupied);
            var count = new AtomicInteger();
            var seen = new AtomicInteger(-1);
            var writer = pool.submitGeneric(t -> seen.set(count.get()), new MixedDispatchBench.Token());
            var finished = new CountDownLatch(N);
            check(writer != null && pool.submitFastFanout(N, () -> {
                count.incrementAndGet();
                finished.countDown();
            }) == N, "full inbox");
            start.countDown();
            writer.future().get(10, TimeUnit.SECONDS);
            await(finished);
            check(seen.get() >= 0 && seen.get() <= 32 && count.get() == N, "inbox overtook " + seen);
        } finally {
            start.countDown();
            close(pool);
        }
    }

    private static void atCapacity(boolean chain, boolean stop) throws Exception {
        var pool = open(1, 2);
        var start = new CountDownLatch(1);
        var releaseWriter = new CountDownLatch(1);
        try {
            var entered = new CountDownLatch(1);
            var writerRunning = new CountDownLatch(1);
            var count = new AtomicInteger();
            var hooks = new AtomicInteger();
            var releases = new AtomicInteger();
            var visited = new AtomicIntegerArray(N);
            var exec = FlatDagScheduler.launchAsync(pool, graph(chain), id -> {
                if (id == 0) {
                    entered.countDown();
                    await(start);
                }
                check(visited.incrementAndGet(id) == 1, "duplicate node");
                if (chain) check(count.get() == id, "dependency violated");
                count.incrementAndGet();
            }, null, 1, null, hooks::incrementAndGet);
            await(entered);
            var writer = pool.submitGeneric(t -> {
                writerRunning.countDown();
                await(releaseWriter);
            }, new MixedDispatchBench.Token(), releases::incrementAndGet);
            check(writer != null, "writer refused");
            start.countDown();
            await(writerRunning);
            check(count.get() > 0 && count.get() <= 32, "drainer overtook " + count);
            check(!pool.submitFast(() -> {}), "continuation lost its in-flight permit");
            if (stop) {
                var report = pool.shutdown(true, false, 0);
                check(report.queuedDropped() == 1, "missing continuation");
                try {
                    exec.future().get(10, TimeUnit.SECONDS);
                    throw new AssertionError("abandoned graph completed normally");
                } catch (ExecutionException failure) {
                    check(failure.getCause() instanceof CancellationException, "wrong shutdown failure");
                } catch (CancellationException expected) {
                    // A dependent CompletableFuture may expose cancellation directly.
                }
                check(hooks.get() == 0 && count.get() <= 32, "ran abandoned work");
            } else {
                releaseWriter.countDown();
                exec.future().get(10, TimeUnit.SECONDS);
                check(hooks.get() == 1 && count.get() == N, "missing graph work");
            }
            releaseWriter.countDown();
            writer.future().get(10, TimeUnit.SECONDS);
            close(pool);
            check(releases.get() == 1, "writer release");
        } finally {
            start.countDown();
            releaseWriter.countDown();
            if (pool.accepting()) close(pool);
        }
    }

    private static void concurrent() throws Exception {
        var pool = open(4, 32);
        try {
            var graph = graph(false);
            for (int round = 0; round < 50; round++) {
                var hits = new AtomicIntegerArray(N);
                var arrived = new CountDownLatch(1);
                var start = new CountDownLatch(1);
                var exec = FlatDagScheduler.launchAsync(pool, graph, id -> {
                    if (id < 4) { arrived.countDown(); await(start); }
                    check(hits.incrementAndGet(id) == 1, "duplicate work after handoff");
                });
                await(arrived);
                var done = new CountDownLatch(24);
                for (int i = 0; i < 24; i++) {
                    check(pool.submitGeneric(t -> {}, new MixedDispatchBench.Token(), done::countDown)
                        != null, "concurrent submission");
                }
                start.countDown();
                while (exec.tryStealOne()) { /* the host can claim a published successor */ }
                exec.future().get(10, TimeUnit.SECONDS);
                await(done);
                MixedDispatchBench.awaitIdle(pool);
                for (int i = 0; i < N; i++) check(hits.get(i) == 1, "missing node");
            }
        } finally {
            close(pool);
        }
    }

    // A no-op gate in the middle of a chain owns both a real edge and an external
    // permit. Opening either first must leave its successor blocked until both arrive.
    private static void middleGate() throws Exception {
        var gated = FlatDagScheduler.Graph.buildWithGates(5, new int[]{0, 1, 2, 3},
            new int[]{1, 2, 4, 4}, 4, new int[]{1});
        var pool = open(4, 8);
        try {
            for (int i = 0; i < 100; i++) {
                var visits = new AtomicIntegerArray(5);
                var entered = new CountDownLatch(1);
                var proceed = new CountDownLatch(1);
                var exec = FlatDagScheduler.launchAsync(pool, gated, id -> {
                    if (id == 0) {
                        entered.countDown();
                        await(proceed);
                    }
                    check(id != 1 && visits.incrementAndGet(id) == 1, "unexpected node");
                    if (id == 2) check(visits.get(0) == 1, "gate lost predecessor");
                    if (id == 4) check(visits.get(2) == 1 && visits.get(3) == 1, "early fan-in");
                });
                await(entered);
                if (i % 2 == 0) exec.releaseGate(1);
                proceed.countDown();
                if (i % 2 != 0) {
                    MixedDispatchBench.awaitIdle(pool);
                    check(visits.get(2) == 0 && !exec.isDone(), "gate lost permit");
                }
                exec.releaseGate(1);
                exec.future().get(10, TimeUnit.SECONDS);
                check(visits.get(4) == 1, "missed fan-in");
                MixedDispatchBench.awaitIdle(pool);
            }
        } finally {
            close(pool);
        }
    }

    private static void lanes() {
        var pool = open(2, 2);
        String a = "mixed-test-a", b = "mixed-test-b";
        try {
            check(ModLaneCoordinator.tryAcquire(a) && ModLaneCoordinator.tryAcquire(b), "initial keys");
            var started = new CountDownLatch(1);
            var finish = new CountDownLatch(1);
            var done = new CountDownLatch(1);
            var calls = new AtomicInteger();
            check(ModLaneCoordinator.submitExclusive(pool, new String[]{b, a, a}, () -> {
                calls.incrementAndGet();
                started.countDown();
                await(finish);
            }, done::countDown), "queue keys");
            ModLaneCoordinator.release(a);
            check(calls.get() == 0 && ModLaneCoordinator.tryAcquire(a), "partial key acquisition");
            ModLaneCoordinator.release(a);
            ModLaneCoordinator.release(b);
            await(started);
            check(!ModLaneCoordinator.tryAcquire(a) && !ModLaneCoordinator.tryAcquire(b), "key overlap");
            finish.countDown();
            await(done);
            check(calls.get() == 1 && ModLaneCoordinator.tryAcquire(a) && ModLaneCoordinator.tryAcquire(b),
                "keys not released");
            ModLaneCoordinator.release(a);
            ModLaneCoordinator.release(b);
        } finally {
            close(pool);
        }
    }

    public static void main(String[] args) throws Exception {
        inbox();
        for (boolean chain : new boolean[]{false, true}) {
            atCapacity(chain, false);
            atCapacity(chain, true);
        }
        concurrent();
        middleGate();
        lanes();
        System.out.println("Mixed dispatch checks passed");
    }
}
