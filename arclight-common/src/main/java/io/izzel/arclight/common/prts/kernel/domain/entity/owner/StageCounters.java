/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** Observation counters for the stage methods the launch transforms add; off in every decision.
 * Counting is off unless {@code arclight.prts.stageCounters} is set: every stage entry otherwise
 * pays a concurrent map lookup and an adder increment with no reader. */
public final class StageCounters {

    private static final boolean ENABLED = Boolean.getBoolean("arclight.prts.stageCounters");
    private static final Map<String, LongAdder> COUNTS = new ConcurrentHashMap<>();

    private StageCounters() {
    }

    /** Counts one entry of the named stage; called from transformed bytecode. */
    public static void note(String stage) {
        if (!ENABLED) {
            return;
        }
        COUNTS.computeIfAbsent(stage, key -> new LongAdder()).increment();
    }

    /** Counts a batch of entries of the named stage in one adder update. */
    public static void add(String stage, long delta) {
        if (!ENABLED || delta <= 0L) {
            return;
        }
        COUNTS.computeIfAbsent(stage, key -> new LongAdder()).add(delta);
    }

    /** Prints one sorted line per stage; diagnostic only. */
    public static void dump() {
        COUNTS.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> System.out.println("[PRTS] stage " + entry.getKey() + "="
                + entry.getValue().sum()));
    }
}