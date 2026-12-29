/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.wiring;

import io.izzel.arclight.common.prts.kernel.observe.KernelSelfCheck;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(15)
class KernelSelfCheckTest {
    @Test
    void kernelExercisesHandoverAndBothCommitRefusals() {
        List<String> lines = KernelSelfCheck.run();
        assertTrue(lines.contains("selftest.result=ok"),
            () -> lines.stream().filter(line -> line.startsWith("selftest.failure=")).toList().toString());
        assertTrue(lines.contains("selftest.path_commit_steps=1"));
        assertTrue(lines.contains("selftest.path_payload_applied=1"));
        assertTrue(lines.contains("selftest.world_epoch_refusal=WORLD_LIFECYCLE_DENIED"));
        assertTrue(lines.contains("selftest.commit_ring_duplicate=COMMIT_ORDER_VIOLATION"));
        assertTrue(lines.contains("selftest.commit_ring_full=QUEUE_CAP_EXCEEDED capacity=1 depth=1"));
    }

    @Test
    void entityDispatchExercisesTimeoutAndWriteBack() {
        List<String> failures = new ArrayList<>();
        List<String> lines = EntityDomainSelfCheck.run(failures, 100L);
        assertTrue(failures.isEmpty(), failures::toString);
        assertTrue(lines.contains("selftest.dispatch_backpressure=1"));
        assertTrue(lines.contains("selftest.dispatch_late_dropped=1"));
        assertTrue(lines.contains("selftest.dispatch_writeback_tagged=1"));
        assertTrue(lines.contains("selftest.dispatch_writeback_refused=1"));
        assertTrue(lines.contains("selftest.dispatch_settle_landed=0"));
        assertTrue(lines.contains("selftest.dispatch_settle_readback=1"));
    }
}
