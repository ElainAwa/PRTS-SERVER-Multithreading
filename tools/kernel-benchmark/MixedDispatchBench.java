/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.dispatch;

import io.izzel.arclight.common.prts.kernel.arena.ArenaLedger;
import io.izzel.arclight.common.prts.kernel.generic.GenericCancel;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Measures the wait for a generic writer and the time until both the writer and fast work settle. */
public final class MixedDispatchBench {
    private static final int SIZE = 4096;
    private static final int WARMUP = 20;
    private static final int SAMPLES = 41;
    private static final int TIMEOUT = 10;
    private static final String[] CASES = {"inbox", "roots", "chain", "rootsHeavy", "pureInbox", "pureRoots"};

    static final class Token implements GenericCancel {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        public boolean cancel() { return cancelled.compareAndSet(false, true); }
        public boolean cancelled() { return cancelled.get(); }
    }

    private static void require(boolean ok) {
        if (!ok) throw new AssertionError("incomplete dispatch sample");
    }

    private static void await(CountDownLatch latch) {
        try {
            require(latch.await(TIMEOUT, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    // Graph completion may precede the return of an empty pool drainer. Keep
    // administrative work out of the next sample and account for it before shutdown.
    static void awaitIdle(WorkerPool pool) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT);
        while (pool.stock().inFlight() != 0 || pool.stock().running() != 0) {
            if (System.nanoTime() >= deadline) throw new AssertionError("pending " + pool.stock());
            java.util.concurrent.locks.LockSupport.parkNanos(10_000L);
        }
    }

    private static long work(int id, int iterations) {
        long v = id + 1L;
        for (int i = 0; i < iterations; i++) v = Long.rotateLeft(v * 0x9E3779B97F4A7C15L, 17) ^ i;
        return v;
    }

    private static void measure(WorkerPool pool, int width, String shape) throws Exception {
        boolean mixed = !shape.startsWith("pure");
        boolean inbox = shape.equals("inbox") || shape.equals("pureInbox");
        int edges = shape.equals("chain") ? SIZE - 1 : 0;
        int iterations = shape.equals("rootsHeavy") ? 512 : 32;
        int[] from = new int[edges], to = new int[edges];
        for (int i = 0; i < edges; i++) {
            from[i] = i;
            to[i] = i + 1;
        }
        var graph = FlatDagScheduler.Graph.build(SIZE, from, to, edges);
        long[] results = new long[SIZE];
        long[] passed = new long[SAMPLES], waits = new long[SAMPLES], released = new long[SAMPLES];
        long[] total = new long[SAMPLES];
        for (int round = -WARMUP; round < SAMPLES; round++) {
            var entered = new CountDownLatch(width);
            var start = new CountDownLatch(1);
            var writerDone = new CountDownLatch(mixed ? 1 : 0);
            var inboxDone = new CountDownLatch(SIZE);
            var count = new AtomicInteger();
            long[] writer = new long[3];
            Arrays.fill(results, 0);
            require(pool.submitFastFanout(width, () -> {
                entered.countDown();
                await(start);
            }) == width);
            await(entered);
            if (mixed) {
                require(pool.submitGeneric(t -> {
                    writer[0] = System.nanoTime();
                    writer[1] = count.get();
                }, new Token(), () -> {
                    writer[2] = System.nanoTime();
                    writerDone.countDown();
                }) != null);
            }
            FlatDagScheduler.Execution execution = null;
            if (inbox) {
                require(pool.submitFastFanout(SIZE, () -> {
                    int id = count.getAndIncrement();
                    results[id] = work(id, iterations);
                    inboxDone.countDown();
                }) == SIZE);
            } else {
                execution = FlatDagScheduler.launchAsync(pool, graph, id -> {
                    count.incrementAndGet();
                    results[id] = work(id, iterations);
                });
            }
            long begin = System.nanoTime();
            start.countDown();
            await(writerDone);
            if (inbox) await(inboxDone);
            else execution.future().get(TIMEOUT, TimeUnit.SECONDS);
            long elapsed = System.nanoTime() - begin;
            awaitIdle(pool);
            require(count.get() == SIZE);
            for (int i = 0; i < SIZE; i++) require(results[i] == work(i, iterations));
            if (round >= 0) {
                passed[round] = writer[1];
                waits[round] = mixed ? writer[0] - begin : 0;
                released[round] = mixed ? writer[2] - begin : 0;
                total[round] = elapsed;
            }
        }
        for (long[] samples : new long[][]{passed, waits, released, total}) Arrays.sort(samples);
        int mid = SAMPLES / 2, p95 = (int) Math.ceil(SAMPLES * .95) - 1;
        System.out.printf(Locale.ROOT, "%d,%s,%d,%d,%d,%d,%d,%d,%.2f%n", width, shape, passed[mid],
            waits[mid], waits[p95], released[mid], total[mid], total[p95], SIZE * 1000.0 / total[mid]);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("workers,shape,overtook50,wait50ns,wait95ns,release50ns,total50ns,total95ns,MnodesPerSec");
        for (int width : new int[]{1, 2}) {
            var pool = WorkerPool.open(new WorkerPool.Spec(width, "mixed-", 5, SIZE + 16, 1),
                0, new DispatchReadings(), new ArenaLedger());
            try {
                for (String shape : CASES) measure(pool, width, shape);
            } finally {
                var report = pool.shutdown(true, true, 5000);
                if (!report.terminated() || report.remainingInFlight() != 0 || report.queuedDropped() != 0)
                    throw new AssertionError("shutdown " + report);
            }
        }
    }
}
