/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

// Workers own disjoint half-open ranges. The host reads the flags only after the wave joins.
final class SpawnRetries {
    private final boolean[] retry;
    private final AtomicReference<Throwable> firstFailure = new AtomicReference<>();

    SpawnRetries(int chunks) {
        retry = new boolean[chunks];
    }

    void failed(int firstUnfinished, int end, Throwable cause) {
        Arrays.fill(retry, firstUnfinished, end, true);
        firstFailure.compareAndSet(null, cause);
    }

    Throwable failure() {
        return firstFailure.get();
    }

    void replay(IntConsumer serial) {
        for (int i = 0; i < retry.length; i++) {
            if (retry[i]) {
                serial.accept(i);
            }
        }
    }
}
