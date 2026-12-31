/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

// Saturated callbacks, graph reuse and both worker parking mechanisms.
final class MixedDispatchProgress {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void await(CountDownLatch latch) {
        try {
            check(latch.await(10, TimeUnit.SECONDS), "timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static WorkerPool open(int width, int cap) {
        return WorkerPool.open(new WorkerPool.Spec(width, "progress-", 5, cap, 1),
            0, new DispatchReadings(), new ArenaLedger());
    }

    private static void close(WorkerPool pool) {
        var report = pool.shutdown(true, true, 5000);
        check(report.terminated() && report.remainingInFlight() == 0 && pool.stock().tokens() == 0,
            "leak " + report);
    }

    // Three graphs share the only permit. The caller waits on notifications
    // alone, so a missing handoff cannot be hidden by host assistance.
    private static void saturated(boolean generic, boolean stop, boolean join) throws Exception {
        var pool = open(1, 1);
        var published = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        var visits = new AtomicIntegerArray(9);
        var hooks = new AtomicInteger();
        var children = new FlatDagScheduler.Execution[3];
        var chain = FlatDagScheduler.Graph.build(3, new int[]{2, 1}, new int[]{1, 0}, 2);
        var roots = FlatDagScheduler.Graph.build(3, new int[0], new int[0], 0);
        var gated = FlatDagScheduler.Graph.buildWithGates(3, new int[]{0, 1}, new int[]{1, 2}, 2, new int[]{0});
        children[2] = FlatDagScheduler.launchAsync(pool, gated, id -> visits.incrementAndGet(6 + id),
            null, 1, null, hooks::incrementAndGet);
        Runnable callback = () -> {
            children[0] = FlatDagScheduler.launchAsync(pool, chain, id -> {
                if (id != 2) check(visits.get(id + 1) == 1, "wrong chain order");
                visits.incrementAndGet(id);
            }, null, 1, null, hooks::incrementAndGet);
            children[1] = FlatDagScheduler.launchAsync(pool, roots, id -> visits.incrementAndGet(3 + id),
                null, 1, null, hooks::incrementAndGet);
            children[2].releaseGate(0);
            published.countDown();
            await(release);
            if (!generic && join) children[0].await(false, false);
        };
        try {
            if (generic) {
                check(pool.submitGeneric(t -> callback.run(), new MixedDispatchBench.Token(), () -> {
                    if (join) children[0].await(false, false);
                    returned.countDown();
                }) != null, "generic callback refused");
            } else {
                check(pool.submitFast(() -> {
                    callback.run();
                    returned.countDown();
                    throw new IllegalStateException("throw after registration");
                }), "fast callback refused");
            }
            await(published);
            check(!pool.submitFast(() -> {}) && hooks.get() == 0, "permit released early");
            if (stop) pool.shutdown(true, false, 0);
            release.countDown();
            await(returned);
            for (var child : children) {
                try {
                    child.future().get(10, TimeUnit.SECONDS);
                    check(!stop, "abandoned work completed normally");
                } catch (ExecutionException e) {
                    if (!stop || !(e.getCause() instanceof CancellationException)) throw e;
                } catch (CancellationException e) {
                    if (!stop) throw e;
                }
            }
            MixedDispatchBench.awaitIdle(pool);
            check(hooks.get() == (stop ? 0 : 3), "wrong hook count");
            for (int i = 0; i < visits.length(); i++) {
                check(visits.get(i) == (stop || i == 6 ? 0 : 1), "lost or repeated child node " + i);
            }
        } finally {
            release.countDown();
            close(pool);
        }
    }

    // The release hook may submit the next job in a generic cohort. The child
    // graph must neither prevent that admission nor lose its own continuation.
    private static void reuseReleasedSlot() throws Exception {
        var pool = open(1, 1);
        var returned = new CountDownLatch(1);
        var next = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var roots = FlatDagScheduler.Graph.build(64, new int[0], new int[0], 0);
        var children = new FlatDagScheduler.Execution[2];
        try {
            check(pool.submitGeneric(t -> {
                children[0] = FlatDagScheduler.launchAsync(pool, roots, id -> calls.incrementAndGet());
                throw new IllegalStateException("throw after child registration");
            }, new MixedDispatchBench.Token(), () -> {
                if (pool.submitGeneric(t -> next.countDown(), new MixedDispatchBench.Token()) != null) {
                    children[1] = FlatDagScheduler.launchAsync(pool, roots, id -> calls.incrementAndGet());
                }
                returned.countDown();
            }) != null, "first job refused");
            await(returned);
            check(children[1] != null, "child blocked release-hook submission");
            await(next);
            for (var child : children) child.future().get(10, TimeUnit.SECONDS);
            MixedDispatchBench.awaitIdle(pool);
            check(calls.get() == 128, "release hook lost children");
        } finally {
            close(pool);
        }
    }

    // All parents can occupy workers while every child has a queued drainer.
    // Even a non-stealing host must be able to wait for these callbacks to return.
    private static void queuedChildren(int width, boolean generic) {
        var pool = open(width, width * 3);
        var entered = new CountDownLatch(width);
        var launched = new CountDownLatch(width);
        var returned = new CountDownLatch(width);
        var calls = new AtomicInteger();
        var hooks = new AtomicInteger();
        var graph = FlatDagScheduler.Graph.build(3, new int[]{0, 1}, new int[]{1, 2}, 2);
        var failure = new IllegalArgumentException("nested node");
        Runnable parent = () -> {
            entered.countDown();
            await(entered);
            var child = FlatDagScheduler.launchAsync(pool, graph, id -> {
                calls.incrementAndGet();
                if (id == 1) throw failure;
            }, null, 1, null, hooks::incrementAndGet);
            launched.countDown();
            await(launched);
            try {
                child.await(false, false);
            } catch (IllegalArgumentException expected) {
                if (expected == failure) returned.countDown();
            }
        };
        try {
            for (int i = 0; i < width; i++) {
                if (generic) {
                    check(pool.submitGeneric(t -> parent.run(), new MixedDispatchBench.Token()) != null,
                        "generic parent refused");
                } else {
                    check(pool.submitFast(parent), "fast parent refused");
                }
            }
            await(returned);
            MixedDispatchBench.awaitIdle(pool);
            check(calls.get() == 3 * width && hooks.get() == width, "incorrect child counts");
        } finally {
            close(pool);
        }
    }

    // A waiter outside the target pool must not consume its ready nodes
    // when host assistance is off and a consumer is already scheduled.
    private static void outsideWaiter(boolean foreign) {
        var target = open(1, 2);
        var other = foreign ? open(1, 1) : null;
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var returned = new CountDownLatch(1);
        var helped = new AtomicInteger();
        try {
            check(target.submitFast(() -> {
                started.countDown();
                await(release);
            }), "blocker refused");
            await(started);
            var graph = FlatDagScheduler.Graph.build(1, new int[0], new int[0], 0);
            var child = FlatDagScheduler.launchAsync(target, graph, id -> {
                if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread worker
                        && worker.ownerPool == target) helped.incrementAndGet();
            });
            Runnable waiter = () -> {
                child.await(false, false, () -> {
                    release.countDown();
                    return false;
                });
                returned.countDown();
            };
            if (foreign) check(other.submitFast(waiter), "foreign waiter refused");
            else waiter.run();
            await(returned);
            check(helped.get() == 1, "waiter crossed the pool boundary");
        } finally {
            release.countDown();
            close(target);
            if (other != null) close(other);
        }
    }

    private static void reuse() throws Exception {
        int n = 1025;
        int[] from = new int[n - 1], to = new int[n - 1];
        for (int i = 1; i < n; i++) {
            from[i - 1] = n - i;
            to[i - 1] = n - i - 1;
        }
        var chain = FlatDagScheduler.Graph.build(n, from, to, n - 1);
        var roots = FlatDagScheduler.Graph.build(n, from, to, 0);
        for (int i = 1; i < n; i++) {
            from[i - 1] = (i - 1) / 2;
            to[i - 1] = i;
        }
        var tree = FlatDagScheduler.Graph.build(n, from, to, n - 1);
        var pool = open(4, 12);
        try {
            for (var graph : new FlatDagScheduler.Graph[]{chain, roots, tree}) {
                int first = graph.initialReadyNodes()[0];
                graph.initialReadyNodes()[0] = -1;
                check(graph.initialReadyNodes()[0] == first, "root snapshot mutated a graph");
                for (int round = 0; round < 12; round++) {
                    var hits = new AtomicIntegerArray(2 * n);
                    var executions = new FlatDagScheduler.Execution[2];
                    for (int i = 0; i < executions.length; i++) {
                        int base = i * n;
                        executions[i] = FlatDagScheduler.launchAsync(pool, graph, id -> {
                            if (graph == chain && id + 1 < n) check(hits.get(base + id + 1) == 1, "early link");
                            if (graph == tree && id > 0) check(hits.get(base + (id - 1) / 2) == 1, "early fork");
                            check(hits.incrementAndGet(base + id) == 1, "duplicate node");
                        }, null, i == 0 ? 1 : 4);
                    }
                    while (executions[0].tryStealOne() | executions[1].tryStealOne()) {
                        // Both cursors must remain independent on the same immutable graph.
                    }
                    for (var e : executions) e.future().get(10, TimeUnit.SECONDS);
                    for (int i = 0; i < hits.length(); i++) check(hits.get(i) == 1, "lost node");
                    MixedDispatchBench.awaitIdle(pool);
                }
            }
            var calls = new AtomicInteger();
            var gated = new AtomicInteger();
            var lane = FlatDagScheduler.launchAsync(pool, chain, id -> {
                check(calls.incrementAndGet() == n - id, "lane reordered the chain");
                if (id == 511) check(gated.get() == 1, "lane bypassed");
            }, (target, id, body) -> {
                if (id != 511) return false;
                return target.submitFast(() -> {
                    gated.incrementAndGet();
                    body.run();
                });
            }, 4);
            lane.future().get(10, TimeUnit.SECONDS);
            check(calls.get() == n && gated.get() == 1, "lane lost a link");
        } finally {
            close(pool);
        }
    }

    private static void finalNode(int n, boolean stop) throws Exception {
        int[] from = new int[n - 1];
        for (int i = 0; i < from.length; i++) from[i] = i + 1;
        var graph = FlatDagScheduler.Graph.build(n, from, new int[n - 1], n - 1);
        var pool = open(2, 3);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var others = new CountDownLatch(n - 2);
        var calls = new AtomicInteger();
        var hooks = new AtomicInteger();
        int[] rows = new int[n];
        try {
            var exec = FlatDagScheduler.launchAsync(pool, graph, id -> {
                if (id == 0) {
                    for (int i = 1; i < n; i++) check(rows[i] == i, "missing root writes");
                    calls.incrementAndGet();
                } else {
                    if (id == 1) {
                        entered.countDown();
                        await(release);
                    }
                    rows[id] = id;
                    if (id != 1) others.countDown();
                }
            }, null, 2, null, hooks::incrementAndGet);
            await(entered);
            while (exec.tryStealOne()) { /* compete for independent roots */ }
            await(others);
            check(!exec.isDone() && calls.get() == 0, "early final node");
            if (stop) pool.shutdown(true, false, 0);
            release.countDown();
            try {
                exec.future().get(10, TimeUnit.SECONDS);
                check(!stop, "unstarted final node escaped shutdown");
            } catch (ExecutionException e) {
                if (!stop || !(e.getCause() instanceof CancellationException)) throw e;
            } catch (CancellationException e) {
                if (!stop) throw e;
            }
            check(hooks.get() == (stop ? 0 : 1) && calls.get() == hooks.get(), "final node count");
        } finally {
            release.countDown();
            close(pool);
        }

        // A host steal runs exactly one callback. Node zero must occupy its own turn.
        var serial = FlatDagScheduler.launchAsync(null, graph, id -> calls.incrementAndGet());
        for (int i = 1; i < n; i++) check(serial.tryStealOne() && !serial.isDone(), "early host finish");
        check(serial.tryStealOne() && serial.isDone() && !serial.tryStealOne(), "last host turn");
    }

    // One slow root must not hide the rest of its range from the other worker.
    private static void blockedRoot(int n) throws Exception {
        var pool = open(2, 4);
        var graph = FlatDagScheduler.Graph.build(n, new int[0], new int[0], 0);
        var blocked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var rest = new CountDownLatch(n - 1);
        var visits = new AtomicIntegerArray(n);
        try {
            var exec = FlatDagScheduler.launchAsync(pool, graph, id -> {
                check(visits.incrementAndGet(id) == 1, "duplicate independent root");
                if (id == 0) {
                    blocked.countDown();
                    await(release);
                } else {
                    rest.countDown();
                }
            });
            await(blocked);
            await(rest);
            check(!exec.isDone(), "completed with a root still writing");
            release.countDown();
            exec.future().get(10, TimeUnit.SECONDS);
            for (int i = 0; i < n; i++) check(visits.get(i) == 1, "stranded independent root");
        } finally {
            release.countDown();
            close(pool);
        }
    }

    // Multiple publishers race to append their children. Every child must
    // see the parent's nonvolatile write and reach the join exactly once.
    private static void wideFork() throws Exception {
        int parents = 16, width = 65, leaves = parents * width;
        int last = parents + leaves;
        int[] from = new int[leaves * 2], to = new int[leaves * 2];
        for (int i = 0; i < leaves; i++) {
            from[i] = i / width;
            to[i] = from[i + leaves] = parents + i;
            to[i + leaves] = last;
        }
        var graph = FlatDagScheduler.Graph.build(last + 1, from, to, from.length);
        var pool = open(4, 12);
        try {
            for (int round = 0; round < 32; round++) {
                int[] rows = new int[last + 1];
                var exec = FlatDagScheduler.launchAsync(pool, graph, id -> {
                    if (id == last) {
                        for (int i = 0; i < last; i++) check(rows[i] == 1, "early join");
                    } else if (id >= parents) {
                        check(rows[(id - parents) / width] == 1, "parent not published");
                    }
                    check(++rows[id] == 1, "repeated fork node");
                });
                while (exec.tryStealOne()) { /* race the range publications */ }
                exec.future().get(10, TimeUnit.SECONDS);
                check(rows[last] == 1, "missing final node");
                MixedDispatchBench.awaitIdle(pool);
            }
        } finally {
            close(pool);
        }
    }

    // The last child also depends on a held gate. A fast publication path
    // must inspect the entire fork and preserve the other incoming edge.
    private static void delayedInput() {
        int[] from = new int[65], to = new int[65];
        for (int i = 0; i < 64; i++) to[i] = i + 1;
        from[64] = 65;
        to[64] = 64;
        var graph = FlatDagScheduler.Graph.buildWithGates(66, from, to, 65, new int[]{65});
        var visits = new AtomicIntegerArray(66);
        var exec = FlatDagScheduler.launchAsync(null, graph, id -> visits.incrementAndGet(id));
        for (int i = 0; i < 64; i++) check(exec.tryStealOne(), "lost child before gate");
        check(!exec.tryStealOne() && visits.get(64) == 0, "bypassed second input");
        exec.releaseGate(65);
        check(exec.tryStealOne() && exec.isDone(), "missing child after release");
        exec.await(false, true);
        for (int i = 0; i < 65; i++) check(visits.get(i) == 1, "wrong child count");

        var plain = FlatDagScheduler.Graph.build(65, from, to, 64);
        var seen = new AtomicInteger();
        var lane = FlatDagScheduler.launchAsync(null, plain, id -> {}, (pool, id, body) -> {
            if (id != 64) return false;
            seen.incrementAndGet();
            body.run();
            return true;
        }, 1);
        lane.await(false, true);
        check(seen.get() == 1, "wide fork bypassed lane");
    }

    private static void excessHelpers() throws Exception {
        var pool = open(1, 2);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        try {
            var roots = FlatDagScheduler.Graph.build(256, new int[0], new int[0], 0);
            var graph = FlatDagScheduler.launchAsync(pool, roots, id -> {
                started.countDown();
                await(release);
                calls.incrementAndGet();
            }, null, 256);
            await(started);
            var writer = pool.submitGeneric(t -> {}, new MixedDispatchBench.Token());
            check(writer != null, "surplus helpers occupied the last permit");
            release.countDown();
            writer.future().get(10, TimeUnit.SECONDS);
            graph.future().get(10, TimeUnit.SECONDS);
            check(calls.get() == 256, "clipped graph lost roots");
        } finally {
            release.countDown();
            close(pool);
        }
    }

    private static void roster(int width) {
        var pool = open(width, width + 1);
        var release = new CountDownLatch(1);
        try {
            var all = new CountDownLatch(width);
            check(pool.submitFastFanout(width, () -> {
                all.countDown();
                await(release);
            }) == width, "roster admission");
            await(all);
            release.countDown();
            MixedDispatchBench.awaitIdle(pool);
            for (int i = 0; i < 32; i++) {
                var done = new CountDownLatch(1);
                check(pool.submitFast(done::countDown), "single admission");
                await(done);
            }
        } finally {
            release.countDown();
            close(pool);
        }
    }

    private static void serialOrder(FlatDagScheduler.Graph graph, int... expected) {
        int[] index = {0};
        FlatDagScheduler.execute(null, graph, node -> {
            check(node == expected[index[0]++], "host order changed");
        }, false, false);
        check(index[0] == expected.length, "missing host node");
        var failure = new IllegalStateException("host failure");
        index[0] = 0;
        try {
            FlatDagScheduler.execute(null, graph, node -> {
                if (++index[0] == 2) throw failure;
            }, false, false);
            throw new AssertionError("host failure ignored");
        } catch (IllegalStateException error) {
            check(error == failure && index[0] == 2, "host continued after failure");
        }
    }

    private static void serial() {
        serialOrder(FlatDagScheduler.Graph.build(3, new int[0], new int[0], 0), 0, 1, 2);
        serialOrder(FlatDagScheduler.Graph.build(3, new int[]{2, 1}, new int[]{1, 0}, 2), 2, 1, 0);
        serialOrder(FlatDagScheduler.Graph.build(3, new int[]{1, 2}, new int[]{0, 0}, 2), 1, 2, 0);
        serialOrder(FlatDagScheduler.Graph.build(5, new int[]{1, 1, 4}, new int[]{3, 0, 2}, 3),
            1, 4, 3, 0, 2);
        serialOrder(FlatDagScheduler.Graph.buildWithBarriers(4, new int[]{0, 1, 2},
            new int[]{2, 2, 3}, 3, null, 2, 1), 0, 1, 3);
    }

    static void run() throws Exception {
        serial();
        for (boolean generic : new boolean[]{false, true}) {
            saturated(generic, false, false);
            saturated(generic, false, true);
            saturated(generic, true, false);
        }
        for (int width : new int[]{1, 2, 4}) {
            queuedChildren(width, false);
            queuedChildren(width, true);
        }
        outsideWaiter(false);
        outsideWaiter(true);
        reuseReleasedSlot();
        reuse();
        for (int n : new int[]{129, 1026}) {
            finalNode(n, false);
            finalNode(n, true);
        }
        wideFork();
        delayedInput();
        for (int n : new int[]{511, 512, 513, 1027, 4097}) {
            blockedRoot(n);
        }
        excessHelpers();
        for (int width : new int[]{1, 64, 65}) roster(width);
    }
}
