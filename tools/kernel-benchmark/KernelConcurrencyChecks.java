/* SPDX-License-Identifier: GPL-3.0-or-later */
import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler;
import io.izzel.arclight.common.prts.kernel.dispatch.FlatDagScheduler.Graph;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.RegionSingleWriter;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises scheduling and I/O liveness without a running Minecraft server. */
public final class KernelConcurrencyChecks {
    public static void main(String[] args) throws Exception {
        neighborhoods();
        coldRejection();
        playerQueue();
        regionWrites();
        ranges();
        dag();
        System.out.println("Kernel concurrency checks passed");
    }

    private static void check(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }

    private static void neighborhoods() {
        Random random = new Random(1001);
        for (int trial = 0; trial < 200; trial++) {
            int n = 64;
            long[] keys = new long[n];
            int[] radii = new int[n];
            int[] weights = new int[n];
            for (int i = 0; i < n; i++) {
                int x = i % 8 - 4;
                int z = i / 8 - 4;
                if (trial % 3 == 1 && i >= n / 2) {
                    x += 100_000;
                }
                keys[i] = (x & 0xffffffffL) | ((long) z << 32);
                radii[i] = random.nextInt(3);
                weights[i] = random.nextInt(10);
            }
            if (trial % 3 == 2) {
                keys[n - 1] = keys[0];
            }
            boolean mixed = trial % 2 == 0;
            Graph graph = mixed ? Graph.buildHeterogeneousChunkNeighborhood(keys, weights, radii)
                : Graph.buildChunkNeighborhood(keys, weights, 2);
            int edges = 0;
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < i; j++) {
                    int dx = Math.abs((int) keys[i] - (int) keys[j]);
                    int dz = Math.abs((int) (keys[i] >>> 32) - (int) (keys[j] >>> 32));
                    boolean conflict = Math.max(dx, dz) <= (mixed ? radii[i] + radii[j] : 2);
                    check((graph.hasEdge(i, j) ^ graph.hasEdge(j, i)) == conflict, "wrong conflict");
                    if (conflict) {
                        edges++;
                    }
                }
            }
            check(graph.edgeCount() == edges && graph.longestPathDepth() > 0, "bad CSR");
        }
    }

    private static void coldRejection() {
        var first = new AtomicReference<Runnable>();
        var executor = new ChunkColdExecutor(task -> {
            if (!first.compareAndSet(null, task)) {
                throw new RejectedExecutionException();
            }
        }, 1);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            int index = i;
            check(executor.submit(ChunkColdExecutor.Priority.BACKGROUND, () -> order.add(index)), "submit");
        }
        first.get().run();
        check(executor.queued() == 0 && executor.inFlight() == 0 && executor.completed() == 100, "cold backlog");
        for (int i = 0; i < 100; i++) {
            check(order.get(i) == i, "cold order");
        }
    }

    private static void playerQueue() throws Exception {
        UUID id = UUID.randomUUID();
        List<Integer> order = new ArrayList<>();
        var callback = new AtomicReference<Runnable>();
        SaveParallelRuntime.submitPlayerIo(id, task -> callback.compareAndSet(null, task), () -> {
            order.add(1);
            throw new IllegalStateException("expected simulated player save failure");
        });
        SaveParallelRuntime.submitPlayerIo(id, task -> false, () -> order.add(2));
        callback.get().run();
        CompletableFuture.runAsync(() -> SaveParallelRuntime.awaitPlayerIo(id)).get(5, TimeUnit.SECONDS);
        SaveParallelRuntime.submitPlayerIo(id, task -> {
            task.run();
            return false;
        }, () -> order.add(3));
        check(order.equals(List.of(1, 2, 3)), "player lane stuck or replayed");
    }

    private static void regionWrites() throws Exception {
        RegionSingleWriter writer = new RegionSingleWriter();
        int writers = 8;
        var started = new CountDownLatch(writers);
        try (var threads = java.util.concurrent.Executors.newFixedThreadPool(writers)) {
            List<java.util.concurrent.Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < writers; i++) {
                String file = "region-" + i;
                tasks.add(threads.submit(() -> {
                    writer.write(file, 2, () -> rendezvous(started));
                    for (int j = 0; j < 1000; j++) {
                        writer.write(file, 2, () -> { throw new AssertionError("duplicate"); });
                        writer.write(file, 1, () -> { throw new AssertionError("stale"); });
                    }
                }));
            }
            for (var task : tasks) {
                task.get(10, TimeUnit.SECONDS);
            }
        }
        check(writer.maxActiveWriters() == writers, "region concurrency");
        check(writer.staleRejected() == 8000 && writer.idempotent() == 8000, "lost statistics");
    }

    private static WorkerPool pool(int width, int cap) {
        return WorkerPool.open(new WorkerPool.Spec(width, "prts-check-", 5, cap, 1),
            0, new DispatchReadings(), new ArenaLedger());
    }

    private static void rendezvous(CountDownLatch barrier) {
        barrier.countDown();
        try {
            check(barrier.await(5, TimeUnit.SECONDS), "missing participants " + barrier.getCount());
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void ranges() {
        WorkerPool pool = pool(32, 128);
        try {
            CountDownLatch ready = new CountDownLatch(32);
            var seen = new AtomicIntegerArray(8192);
            pool.parallelFor(seen.length(), 1, (from, to) -> {
                rendezvous(ready);
                for (int i = from; i < to; i++) {
                    seen.incrementAndGet(i);
                }
            });
            for (int i = 0; i < seen.length(); i++) {
                check(seen.get(i) == 1, "range coverage");
            }
            int slots = pool.parallelForIndexed(5000, 13, 3, (slot, from, to) ->
                check(slot >= 0 && slot < 3, "scratch overflow"));
            check(slots == 3, "slot limit");
            var sum = new AtomicInteger();
            pool.parallelFor(64, 1, (from, to) ->
                pool.parallelFor(19, 1, (a, b) -> sum.addAndGet((to - from) * (b - a))));
            check(sum.get() == 64 * 19, "nested range");
            try {
                pool.parallelFor(4096, 1, (a, b) -> { throw new IllegalArgumentException("injected"); });
                throw new AssertionError("lost range failure");
            } catch (IllegalArgumentException expected) {
                check("injected".equals(expected.getMessage()), "wrong failure");
            }
        } finally {
            check(pool.shutdown(true, true, 5000).terminated(), "range shutdown");
        }
    }

    private static void dag() throws Exception {
        WorkerPool pool = pool(8, 4);
        try {
            int n = 512;
            int[] from = new int[n];
            int[] to = new int[n];
            for (int i = 0; i < n; i++) {
                from[i] = i;
                to[i] = n;
            }
            Graph graph = Graph.buildWithGates(n + 1, from, to, n, new int[]{0});
            for (int round = 0; round < 200; round++) {
                var runs = new AtomicIntegerArray(n + 1);
                var execution = FlatDagScheduler.launchAsync(pool, graph, node -> {
                    check(runs.incrementAndGet(node) == 1, "duplicate node");
                    if (node == n) {
                        for (int i = 1; i < n; i++) {
                            check(runs.get(i) == 1, "predecessor missing");
                        }
                    }
                });
                execution.releaseGate(0);
                execution.releaseGate(0);
                execution.await(false, false);
                execution.future().get(5, TimeUnit.SECONDS);
                check(runs.get(0) == 0 && runs.get(n) == 1, "gate or sink");
            }
        } finally {
            check(pool.shutdown(true, true, 5000).terminated(), "DAG shutdown");
        }
    }
}
