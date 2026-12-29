/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

import io.izzel.arclight.common.prts.kernel.dispatch.DispatchReadings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class WaveCompletionTest {
    private static void waitFor(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            throw new AssertionError(error);
        }
    }

    private static WorkerPool pool(int n) {
        return WorkerPool.open(new WorkerPool.Spec(n, "free-wave-", 5, 8, 1), 0, new DispatchReadings(), null);
    }

    private static ModTopologyWaveRuntime.ActiveWave start(WorkerPool pool, int n, Runnable body) {
        var units = new ArrayList<ModTopologyWaveRuntime.WorkUnit>();
        for (int i = 0; i < n; i++) {
            units.add(new ModTopologyWaveRuntime.WorkUnit("test", "wave", ModDomain.Kind.CENTRAL_HUB,
                ModDomain.Tier.L2_REGION, "cell:" + i, "", new long[]{16L * i}, 0, body));
        }
        var prepared = ModTopologyWaveRuntime.prepareWave("test", units);
        assertEquals(n, prepared.islandCount());
        assertTrue(prepared.allMutexFree());
        var wave = ModTopologyWaveRuntime.launchPreparedWaveAsync(
            pool, null, ModDomain.Kind.CENTRAL_HUB, prepared, false);
        assertNotNull(wave);
        return wave;
    }

    @Test
    void cancellingOneObserverCannotBypassAnActiveWriter() {
        var pool = pool(1);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            var wave = start(pool, 1, () -> {
                started.countDown();
                waitFor(release);
            });
            waitFor(started);
            var observer = wave.future();
            assertTrue(wave.future().cancel(false));
            assertFalse(wave.isDone());
            assertFalse(observer.isDone());
            release.countDown();
            wave.awaitAndFinishOnHost();
            observer.join();
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }

    @Test
    void droppingAHelperClosesOnlyUnclaimedIslands() throws Exception {
        var pool = pool(2);
        var occupied = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        AtomicInteger effects = new AtomicInteger();
        try {
            assertTrue(pool.submitFast(() -> {
                occupied.countDown();
                waitFor(release);
            }));
            waitFor(occupied);
            var wave = start(pool, 3, () -> {
                started.countDown();
                waitFor(release);
                effects.incrementAndGet();
            });
            waitFor(started);
            var observer = wave.future();
            assertEquals(1, pool.shutdown(true, false, 1).queuedDropped());
            assertFalse(observer.isDone());
            release.countDown();
            observer.handle((value, error) -> null).get(5, TimeUnit.SECONDS);
            assertEquals(1, effects.get());
            assertTrue(wave.isDone());
            assertInstanceOf(CancellationException.class, assertThrows(CompletionException.class, observer::join)
                .getCause());
            assertThrows(CancellationException.class, wave::awaitAndFinishOnHost);
        } finally {
            release.countDown();
            pool.shutdown(true, true, 1000);
        }
    }
}
