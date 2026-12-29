/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.tick;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpawnRetriesTest {
    @Test
    void failuresDoNotReplaySuccessfulNeighborsOrPrefixes() {
        SpawnRetries retries = new SpawnRetries(193);
        var first = new IllegalStateException();
        retries.failed(3, 5, first);
        retries.failed(191, 193, new AssertionError());
        List<Integer> replay = new ArrayList<>();
        retries.replay(replay::add);
        assertEquals(List.of(3, 4, 191, 192), replay);
        assertSame(first, retries.failure());
    }
}
