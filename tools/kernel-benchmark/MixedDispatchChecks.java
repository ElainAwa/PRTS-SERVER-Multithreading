/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModLaneCoordinator;

import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;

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
            check(count.get() > 0 && count.get() <= WorkerPool.DRAIN_BURST, "drainer overtook " + count);
            check(!pool.submitFast(() -> {}), "continuation lost its in-flight permit");
            if (stop) {
                var report = pool.shutdown(true, false, 0);
                check(report.queuedDropped() == 1, "missing continuation");
                cancelled(exec);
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

    private static void localBurst() throws Exception {
        var pool = open(1, 3);
        var start = new CountDownLatch(1);
        try {
            var first = new CountDownLatch(1);
            var last = new CountDownLatch(1);
            var count = new AtomicInteger();
            var seen = new CompletableFuture<Integer>();
            check(pool.submitFast(new Runnable() {
                @Override
                public void run() {
                    first.countDown();
                    await(start);
                    if (count.incrementAndGet() == N) last.countDown();
                    else if (!pool.submitFast(this)) seen.completeExceptionally(new AssertionError("local refusal"));
                }
            }), "first local task");
            await(first);
            check(pool.submitFast(() -> seen.complete(count.get())), "inbox marker");
            start.countDown();
            int overtook = seen.get(10, TimeUnit.SECONDS);
            await(last);
            check(overtook > 0 && overtook <= WorkerPool.FAST_BURST, "local burst " + overtook);
        } finally {
            start.countDown();
            close(pool);
        }
    }

    private static void yieldingInbox() throws Exception {
        var pool = open(1, 3);
        var start = new CountDownLatch(1);
        try {
            var entered = new CountDownLatch(1);
            var count = new AtomicInteger();
            var seen = new CompletableFuture<Integer>();
            check(pool.submitFast(new WorkerPool.SlicedTask() {
                @Override
                boolean runSlice() {
                    int turn = count.incrementAndGet();
                    if (turn == 1) {
                        entered.countDown();
                        await(start);
                        if (!pool.submitFast(() -> seen.complete(count.get()))) {
                            seen.completeExceptionally(new AssertionError("local refusal"));
                        }
                    }
                    return turn < N;
                }

                @Override
                public void dropped() {
                    seen.completeExceptionally(new AssertionError("dropped slice"));
                }
            }), "first slice");
            await(entered);
            start.countDown();
            int overtook = seen.get(10, TimeUnit.SECONDS);
            MixedDispatchBench.awaitIdle(pool);
            check(overtook <= WorkerPool.FAST_BURST && count.get() == N, "inbox burst " + overtook);
        } finally {
            start.countDown();
            close(pool);
        }
    }

    private static void cancelled(FlatDagScheduler.Execution exec) throws Exception {
        cancelled(exec.future());
    }

    private static void cancelled(CompletableFuture<Void> completion) throws Exception {
        try {
            completion.get(10, TimeUnit.SECONDS);
            throw new AssertionError("abandoned graph completed normally");
        } catch (ExecutionException failure) {
            check(failure.getCause() instanceof CancellationException, "wrong shutdown failure");
        } catch (CancellationException expected) {
            // A dependent CompletableFuture may expose cancellation directly.
        }
    }

    private static void closedLaunch() throws Exception {
        var pool = open(1, 1);
        close(pool);
        var count = new AtomicInteger();
        var held = FlatDagScheduler.Graph.buildWithGates(1, new int[0], new int[0], 0, new int[]{0});
        for (var graph : new FlatDagScheduler.Graph[]{graph(true), held}) {
            var exec = FlatDagScheduler.launchAsync(pool, graph, id -> count.incrementAndGet(),
                null, 1, null, count::incrementAndGet);
            cancelled(exec);
            exec.releaseGate(0);
            check(exec.isDone() && count.get() == 0, "closed graph ran a callback");
        }
        var caller = FlatDagScheduler.launchAsync(null, graph(true), id -> count.incrementAndGet());
        caller.await(false, true);
        check(count.get() == N, "caller-only execution");
    }

    // One slot owns the key. Releasing it runs accepted same-key waiters inline.
    // Every graph must settle without a host stealing the ordinary successor.
    private static void lastSlot(int graphs, boolean stop) throws Exception {
        var pool = open(1, 1);
        var entered = new CountDownLatch(1);
        var unlock = new CountDownLatch(1);
        var returning = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var key = "mixed-last-slot";
        var graph = FlatDagScheduler.Graph.build(2, new int[]{0}, new int[]{1}, 1);
        var hooks = new AtomicInteger();
        var visits = new AtomicIntegerArray(2 * graphs);
        var executions = new FlatDagScheduler.Execution[graphs];
        try {
            for (int i = 0; i < graphs; i++) {
                int index = i;
                var gate = new FlatDagScheduler.LaneGate() {
                    @Override
                    public boolean isGatedNode(int id) {
                        return id == 0;
                    }

                    @Override
                    public boolean tryGate(WorkerPool target, int id, Runnable body) {
                        return ModLaneCoordinator.submitExclusive(target, new String[]{key}, body, () -> {
                            if (index == 0) {
                                returning.countDown();
                                await(finish);
                                throw new IllegalStateException("failure after lane release");
                            }
                        });
                    }
                };
                executions[i] = FlatDagScheduler.launchAsync(pool, graph, id -> {
                    check(visits.incrementAndGet(2 * index + id) == 1, "duplicate lane work");
                    if (id == 0) {
                        check(!ModLaneCoordinator.tryAcquire(key), "missing key");
                        entered.countDown();
                        await(unlock);
                    } else {
                        check(visits.get(2 * index) == 1 && ModLaneCoordinator.tryAcquire(key), "early successor");
                        ModLaneCoordinator.release(key);
                    }
                }, gate, 1, null, hooks::incrementAndGet);
                await(entered);
            }
            unlock.countDown();
            await(returning);
            check(!pool.submitFast(() -> {}), "lost lane permit");
            if (stop) pool.shutdown(true, false, 0);
            finish.countDown();
            for (int i = 0; i < graphs; i++) {
                if (stop) cancelled(executions[i]);
                else executions[i].future().get(10, TimeUnit.SECONDS);
                check(visits.get(2 * i) == 1 && visits.get(2 * i + 1) == (stop ? 0 : 1), "lost lane work");
            }
            check(hooks.get() == (stop ? 0 : graphs), "wrong completion count");
            check(ModLaneCoordinator.tryAcquire(key), "leaked key");
            ModLaneCoordinator.release(key);
        } finally {
            unlock.countDown();
            finish.countDown();
            close(pool);
        }
    }

    // A completion callback may await its own graph before the pool can transfer
    // the slot. It must still be allowed to claim the pending successor itself.
    private static void nestedAwait() throws Exception {
        var pool = open(1, 1);
        var published = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var ref = new AtomicReference<FlatDagScheduler.Execution>();
        try {
            var graph = FlatDagScheduler.Graph.build(2, new int[]{0}, new int[]{1}, 1);
            ref.set(FlatDagScheduler.launchAsync(pool, graph, id -> calls.incrementAndGet(),
                (target, id, body) -> id == 0 && ModLaneCoordinator.submitExclusive(target,
                    new String[]{"nested-wait"}, body, () -> {
                        await(published);
                        ref.get().await(false, false);
                        returned.countDown();
                    }), 1));
            published.countDown();
            await(returned);
            ref.get().future().get(10, TimeUnit.SECONDS);
            MixedDispatchBench.awaitIdle(pool);
            check(calls.get() == 2, "nested wait lost work");
        } finally {
            published.countDown();
            close(pool);
        }
    }

    private static void joinedChains() throws Exception {
        int width = 8;
        int[] from = new int[N], to = new int[N];
        for (int i = 0; i < N; i++) {
            from[i] = i;
            to[i] = Math.min(N, i + width);
        }
        var graph = FlatDagScheduler.Graph.build(N + 1, from, to, N);
        var pool = open(4, 8);
        try {
            for (int round = 0; round < 25; round++) {
                var visits = new AtomicIntegerArray(N + 1);
                var hooks = new AtomicInteger();
                var failure = round == 0 ? new IllegalStateException("runner failure") : null;
                var exec = FlatDagScheduler.launchAsync(pool, graph, id -> {
                    if (id == N) {
                        for (int i = N - width; i < N; i++) check(visits.get(i) == 1, "early join");
                    } else if (id >= width) check(visits.get(id - width) == 1, "early link");
                    check(visits.incrementAndGet(id) == 1, "duplicate link");
                    if (id == 31 && failure != null) throw failure;
                }, null, 4, null, () -> {
                    check(visits.get(N) == 1, "early hook");
                    hooks.incrementAndGet();
                });
                if (round % 2 == 0) while (exec.tryStealOne()) { /* compete with inline chains */ }
                try {
                    exec.future().get(10, TimeUnit.SECONDS);
                    check(failure == null, "lost failure");
                } catch (ExecutionException e) {
                    if (e.getCause() != failure) throw e;
                }
                MixedDispatchBench.awaitIdle(pool);
                check(hooks.get() == 1, "completion hook count");
                for (int i = 0; i <= N; i++) check(visits.get(i) == 1, "lost link");
            }
        } finally {
            close(pool);
        }
    }

    private static void rangeAtCapacity(boolean stop) throws Exception {
        var pool = open(1, 2);
        var entered = new CountDownLatch(1);
        var start = new CountDownLatch(1);
        var writing = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var count = new AtomicInteger();
        try {
            var batch = pool.launchRanges(N, 1, N, (a, b) -> {
                if (a == 0) {
                    entered.countDown();
                    await(start);
                }
                check(a == count.getAndIncrement() && b == a + 1, "range order");
            });
            await(entered);
            check(batch.submitted() == 1, "idle copies consumed the last slot");
            var writer = pool.submitGeneric(t -> {
                writing.countDown();
                await(release);
            }, new MixedDispatchBench.Token());
            check(writer != null, "range writer refused");
            start.countDown();
            await(writing);
            int before = count.get();
            check(before > 0 && before <= WorkerPool.DRAIN_BURST, "range burst " + before);
            check(!pool.submitFast(() -> {}), "lost range permit");
            if (stop) {
                check(pool.shutdown(true, false, 0).queuedDropped() == 1, "orphaned range");
                cancelled(batch.future());
            }
            release.countDown();
            writer.future().get(10, TimeUnit.SECONDS);
            if (!stop) batch.future().get(10, TimeUnit.SECONDS);
            check(count.get() == (stop ? before : N), "range completion");
        } finally {
            start.countDown();
            release.countDown();
            close(pool);
        }
    }

    private static void rangeJoin() throws Exception {
        var pool = open(1, 2);
        var first = new CountDownLatch(1);
        var start = new CountDownLatch(1);
        var seen = new AtomicInteger();
        var count = new AtomicInteger();
        try {
            var batch = pool.launchRanges(257, 1, 1, (a, b) -> {
                if (a == 0) {
                    first.countDown();
                    await(start);
                }
                check(count.getAndIncrement() == a, "nested range lost work");
            });
            await(first);
            var writer = pool.submitGeneric(t -> {
                seen.set(count.get());
                batch.awaitAfter(null, false, null, 0L);
            }, new MixedDispatchBench.Token());
            check(writer != null, "join refused");
            start.countDown();
            writer.future().get(10, TimeUnit.SECONDS);
            batch.future().get(10, TimeUnit.SECONDS);
            check(count.get() == 257 && seen.get() > 0 && seen.get() <= WorkerPool.DRAIN_BURST, "nested join");
            MixedDispatchBench.awaitIdle(pool);
        } finally {
            start.countDown();
            close(pool);
        }
    }

    private static void indexedTurns() {
        var pool = open(1, 8);
        try {
            var cursor = new AtomicInteger();
            var atWriter = new AtomicInteger();
            int slots = pool.parallelForIndexed(480, 1, 1, (slot, a, b) -> {
                check(slot == 0 && cursor.getAndSet(b) == a, "indexed scratch changed");
                if (a == 0) {
                    check(pool.submitGeneric(t -> atWriter.set(cursor.get()), new MixedDispatchBench.Token())
                        != null, "indexed writer refused");
                }
            });
            check(slots == 1 && cursor.get() == 480 && atWriter.get() > 0
                && atWriter.get() <= 10 * WorkerPool.DRAIN_BURST,
                "indexed continuation failed");
        } finally {
            close(pool);
        }
    }

    private static void fanoutShutdown() {
        var pool = open(4, 101);
        var all = new CountDownLatch(4);
        var release = new CountDownLatch(1);
        var drops = new AtomicInteger();
        var unexpected = new AtomicInteger();
        var token = new MixedDispatchBench.Token();
        try {
            check(pool.submitFastFanout(4, () -> {
                all.countDown();
                await(release);
            }) == 4, "initial fanout");
            await(all);
            check(pool.submitGenericFanout(32, t -> unexpected.incrementAndGet(), token) == 32, "generic copies");
            WorkerPool.DropAware wave = new WorkerPool.DropAware() {
                @Override
                public void run() {
                    unexpected.incrementAndGet();
                }

                @Override
                public void dropped() {
                    if (drops.incrementAndGet() == 2) throw new IllegalStateException("drop failure");
                }
            };
            check(pool.submitFastFanout(N, wave) == 65, "partial admission");
            check(pool.submitFastFanout(1, wave) == 0, "queue cap exceeded");
            var report = pool.shutdown(true, false, 0);
            check(report.queuedDropped() == 97 && report.remainingInFlight() == 4, "per-copy accounting");
            check(unexpected.get() == 0 && drops.get() == 65, "lost drop");
            check(token.cancelled() && pool.stock().tokens() == 0, "leaked token");
        } finally {
            release.countDown();
            close(pool);
        }
    }

    private static void fanoutRace() throws Exception {
        for (int round = 0; round < 8; round++) {
            var pool = open(4, N);
            var started = new CountDownLatch(4);
            var release = new CountDownLatch(1);
            var visits = new AtomicInteger();
            var discarded = new AtomicInteger();
            try {
                var task = new WorkerPool.DropAware() {
                    @Override
                    public void run() {
                        started.countDown();
                        await(release);
                        visits.incrementAndGet();
                    }

                    @Override
                    public void dropped() {
                        discarded.incrementAndGet();
                    }
                };
                check(pool.submitFastFanout(N, task) == N, "race admission");
                await(started);
                var stop = CompletableFuture.supplyAsync(() -> {
                    await(release);
                    return pool.shutdown(true, true, 5000);
                });
                release.countDown();
                var report = stop.get(10, TimeUnit.SECONDS);
                check(report.terminated() && report.remainingInFlight() == 0, "unfinished race");
                check(visits.get() + discarded.get() == N && discarded.get() == report.queuedDropped(),
                    "racing claims and drops");
            } finally {
                release.countDown();
                close(pool);
            }
        }
    }

    private static void inboxClaims() throws Exception {
        var inbox = new FastInbox();
        Runnable a = () -> {};
        Runnable b = () -> {};
        inbox.offer(a, 3);
        inbox.offer(b, 1);
        inbox.offer(a, 2);
        for (Runnable expected : new Runnable[]{a, a, a, b, a, a}) {
            check(inbox.poll() == expected, "inbox reordered a submission");
        }
        check(inbox.poll() == null, "inbox retained work");

        int width = 6;
        var hits = new AtomicIntegerArray(width * N);
        var start = new CountDownLatch(1);
        var publishing = new AtomicInteger(width);
        try (var executor = Executors.newFixedThreadPool(width * 2)) {
            var tasks = new ArrayList<Future<?>>();
            for (int w = 0; w < width; w++) {
                int base = w * N;
                tasks.add(executor.submit(() -> {
                    await(start);
                    try {
                        for (int i = base; i < base + N; i++) {
                            int id = i;
                            inbox.offer(() -> hits.incrementAndGet(id), 1 + (i % 13));
                        }
                    } finally {
                        publishing.decrementAndGet();
                    }
                }));
                tasks.add(executor.submit(() -> {
                    await(start);
                    while (true) {
                        boolean last = publishing.get() == 0;
                        Runnable task = inbox.poll();
                        if (task != null) task.run();
                        else if (last) return;
                        else Thread.onSpinWait();
                    }
                }));
            }
            start.countDown();
            for (var task : tasks) task.get(10, TimeUnit.SECONDS);
        }
        check(inbox.poll() == null, "undelivered batch");
        for (int i = 0; i < hits.length(); i++) check(hits.get(i) == 1 + (i % 13), "wrong copy count");
    }

    public static void main(String[] args) throws Exception {
        inbox();
        inboxClaims();
        MixedDispatchProgress.run();
        fanoutShutdown();
        fanoutRace();
        rangeAtCapacity(false);
        rangeAtCapacity(true);
        rangeJoin();
        indexedTurns();
        localBurst();
        yieldingInbox();
        closedLaunch();
        for (int graphs : new int[]{1, 16}) {
            lastSlot(graphs, false);
            lastSlot(graphs, true);
        }
        nestedAwait();
        joinedChains();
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
