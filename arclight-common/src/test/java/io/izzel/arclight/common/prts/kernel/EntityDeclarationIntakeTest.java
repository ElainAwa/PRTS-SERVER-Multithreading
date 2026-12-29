/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.jobs.JobDeclaration;
import io.izzel.arclight.common.prts.kernel.shares.ShareClass;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(15)
class EntityDeclarationIntakeTest {
    @Test
    void preservesOriginalTiesWhenAPriorPermutationNoLongerSortsTheRows() {
        for (int workers : new int[]{1, 3, 5}) {
            var pool = open(workers, 16);
            try {
                for (int size : new int[]{0, 1, 256, 1023, 1024, 1537, 2049, 4111, 16384}) {
                    check(pool, size, false);
                    check(pool, size, true);
                }
            } finally {
                assertTrue(pool.shutdown(true, true, 2000).terminated());
            }
        }
    }

    @Test
    void nestedSortMakesProgressWithTheOtherWorkerBusy() throws Exception {
        var pool = open(2, 8);
        var ready = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            assertTrue(pool.submitFast(() -> hold(ready, release)));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            FutureTask<Void> call = new FutureTask<>(() -> check(pool, 2049, false), null);
            assertTrue(pool.submitFast(call));
            call.get(2, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            assertTrue(pool.shutdown(true, true, 2000).terminated());
        }
    }

    @Test
    void inlineFallbackDoesNotCoalesceMergeBoundaries() throws Exception {
        var pool = open(5, 1);
        var ready = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            assertTrue(pool.submitFast(() -> hold(ready, release)));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            check(pool, 5119, true);
        } finally {
            release.countDown();
            assertTrue(pool.shutdown(true, true, 2000).terminated());
        }
    }

    private static WorkerPool open(int workers, int capacity) {
        return WorkerPool.open(new WorkerPool.Spec(workers, "declare-test-", 5, capacity, 1),
            0, new DispatchReadings(), null);
    }

    private static void hold(CountDownLatch ready, CountDownLatch release) {
        ready.countDown();
        try {
            release.await(8, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static void check(WorkerPool pool, int size, boolean permuted) {
        var random = new Random(836L + size);
        var order = IntStream.range(0, size).boxed().toArray(Integer[]::new);
        if (permuted) {
            Collections.shuffle(Arrays.asList(order), random);
        }
        var rows = new JobDeclaration[size];
        for (int i = 0; i < size; i++) {
            String key = "row-" + random.nextInt(71);
            rows[i] = new JobDeclaration(key, order[i], "world", "entity", 0, List.of(), 0, "group", "scope",
                List.of(), List.of(), ShareClass.ENTITY, JobDeclaration.SiteClass.PARALLEL, 0, 1);
        }
        var oracle = Comparator.<Integer, String>comparing(i -> rows[i].key()).thenComparingInt(i -> order[i]);
        int[] expected = IntStream.range(0, size).boxed().sorted(oracle).mapToInt(i -> i).toArray();
        int[] previous = permuted ? Arrays.stream(order).mapToInt(i -> i).toArray() : null;
        assertArrayEquals(expected, EntityDeclarationIntake.sortIndicesParallel(rows, previous, pool));
    }
}
