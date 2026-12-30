/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Process-wide mod-support counters: the first event of a counter is logged at INFO and every
 * thousandth behind it at DEBUG, keeping the console quiet; nothing here throws or blocks. */
public final class PrtsModSupportStats {

    private static final Logger LOGGER = LogManager.getLogger("PRTS-modsupport");

    private static final long REPORT_EVERY = 1000L;

    private static final Map<String, AtomicLong> COUNTERS = new ConcurrentHashMap<>();

    private PrtsModSupportStats() {
    }

    public static void count(String name) {
        count(name, 1L);
    }

    public static void count(String name, long delta) {
        if (delta <= 0L) {
            return;
        }
        long value = COUNTERS.computeIfAbsent(name, key -> new AtomicLong()).addAndGet(delta);
        if (value == delta) {
            LOGGER.info("[PRTS-modsupport] {}: {}", name, value);
        } else if (value % REPORT_EVERY < delta) {
            LOGGER.debug("[PRTS-modsupport] {}: {}", name, value);
        }
    }

    /** @return the value of the counter, or zero when it never fired */
    public static long read(String name) {
        AtomicLong counter = COUNTERS.get(name);
        return counter == null ? 0L : counter.get();
    }
}
