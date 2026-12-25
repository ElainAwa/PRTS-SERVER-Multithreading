/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Exact empty-tick skipping support and lock-free transition offset distribution for MineColonies state machines. */
public final class PrtsStateMachineSkipper {

    private static final int MAX_TICKRATE_VARIANT = 50;
    private static final int EMPTY_MACHINE_SKIP_CAP = 64;
    private static final int LINEAR_SCRATCH_LIMIT = 64;

    private static final AtomicInteger TICK_OFFSET_COUNTER = new AtomicInteger();

    private static final ClassValue<Boolean> STANDARD_TRANSITION_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                Method countdown = type.getMethod("countdownTicksToUpdate", int.class);
                Method setTicks = type.getMethod("setTicksToUpdate", int.class);
                String countdownOwner = countdown.getDeclaringClass().getName();
                String setOwner = setTicks.getDeclaringClass().getName();
                return "com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition"
                    .equals(countdownOwner)
                    && "com.minecolonies.api.entity.ai.statemachine.tickratestatemachine.TickingTransition"
                    .equals(setOwner);
            } catch (Throwable ignored) {
                return Boolean.FALSE;
            }
        }
    };

    private static final ThreadLocal<ScanScratch> SCAN_SCRATCH = ThreadLocal.withInitial(ScanScratch::new);

    private PrtsStateMachineSkipper() {
    }

    /** Bridge implemented by TickingTransition to expose remaining ticks and bulk countdown without reflection. */
    public interface TickingTransitionBridge {

        int prts$ticksToUpdate();

        void prts$applyCountdown(int reduction);

        default boolean prts$isStandardCountdown() {
            return isStandardTransitionClass(this.getClass());
        }
    }

    /** Bridge implemented by BasicStateMachine to expose its current state transition list. */
    public interface BasicStateMachineBridge {
        List<?> prts$currentStateTransitions();
    }

    /** Callback implemented by TickRateStateMachine to flush deferred skips before any structural mutation. */
    public interface SkipAwareStateMachine {
        void prts$onStateMachineMutated();
    }

    /** Returns the next lock-free initial tick offset modulo {@code tickRate}. */
    public static int nextTickOffset(int tickRate) {
        int clampedRate = Math.max(1, tickRate);
        int variant = Math.floorMod(TICK_OFFSET_COUNTER.getAndIncrement(), MAX_TICKRATE_VARIANT);
        return variant % clampedRate;
    }

    /** Checks whether a TickingTransition subclass preserves standard countdown/setter semantics. */
    public static boolean isStandardTransitionClass(Class<?> type) {
        return type != null && STANDARD_TRANSITION_CLASS.get(type);
    }

    /** Per-machine exact empty-tick skip state preserving vanilla countdown semantics bit-for-bit. */
    public static final class SkipState {

        private int skipsRemaining;
        private int deferredCountdown;
        private int activeTickRate;
        private double activeSlownessFactor;

        /** Attempts to consume one guaranteed no-op tick in O(1); returns true if skipped. */
        public boolean trySkipTick(int tickRate, double slownessFactor) {
            if (this.skipsRemaining > 0
                && tickRate > 0
                && tickRate == this.activeTickRate
                && Double.compare(slownessFactor, this.activeSlownessFactor) == 0
                && this.deferredCountdown <= Integer.MAX_VALUE - tickRate) {
                this.deferredCountdown += tickRate;
                this.skipsRemaining--;
                return true;
            }
            return false;
        }

        /** Returns true if any skipped countdown or planned skip window is currently active. */
        public boolean hasPending() {
            return this.deferredCountdown != 0 || this.skipsRemaining != 0;
        }

        /** Flushes any accumulated skipped countdowns onto all active lists and resets the skip window. */
        public void flushAndInvalidate(List<?> l1, List<?> l2, List<?> l3, List<?> l4) {
            if (this.deferredCountdown == 0 && this.skipsRemaining == 0) {
                return;
            }
            int pending = this.deferredCountdown;
            this.deferredCountdown = 0;
            this.skipsRemaining = 0;
            if (pending > 0) {
                applyToList(l1, pending);
                applyToList(l2, pending);
                applyToList(l3, pending);
                applyToList(l4, pending);
            }
        }

        /** Computes the exact number of upcoming ticks where no transition across all four lists can fire. */
        public void planAfterTick(int tickRate, double slownessFactor,
                                  List<?> l1, List<?> l2, List<?> l3, List<?> l4) {
            this.skipsRemaining = 0;
            this.deferredCountdown = 0;
            this.activeTickRate = tickRate;
            this.activeSlownessFactor = slownessFactor;
            if (tickRate <= 0 || l1 == null || l2 == null || l3 == null || l4 == null) {
                return;
            }
            int total = l1.size() + l2.size() + l3.size() + l4.size();
            if (total == 0) {
                this.skipsRemaining = EMPTY_MACHINE_SKIP_CAP;
                return;
            }
            if (!allExceedSingleStep(l1, tickRate)
                || !allExceedSingleStep(l2, tickRate)
                || !allExceedSingleStep(l3, tickRate)
                || !allExceedSingleStep(l4, tickRate)) {
                return;
            }
            int safeSkips = computeExactSafeSkips(tickRate, total, l1, l2, l3, l4);
            if (safeSkips > 0) {
                this.skipsRemaining = safeSkips;
            }
        }

        int skipsRemaining() {
            return this.skipsRemaining;
        }

        int deferredCountdown() {
            return this.deferredCountdown;
        }
    }

    private static void applyToList(List<?> list, int reduction) {
        if (list == null) {
            return;
        }
        for (int i = 0, n = list.size(); i < n; i++) {
            Object entry = list.get(i);
            if (entry instanceof TickingTransitionBridge bridge) {
                bridge.prts$applyCountdown(reduction);
            }
        }
    }

    private static boolean allExceedSingleStep(List<?> list, int tickRate) {
        for (int i = 0, n = list.size(); i < n; i++) {
            Object entry = list.get(i);
            if (!(entry instanceof TickingTransitionBridge bridge) || !bridge.prts$isStandardCountdown()) {
                return false;
            }
            if (bridge.prts$ticksToUpdate() <= tickRate) {
                return false;
            }
        }
        return true;
    }

    private static int computeExactSafeSkips(int tickRate, int total,
                                             List<?> l1, List<?> l2, List<?> l3, List<?> l4) {
        ScanScratch scratch = SCAN_SCRATCH.get();
        if (total <= LINEAR_SCRATCH_LIMIT) {
            scratch.uniqueCount = 0;
            try {
                collectLinear(scratch, l1);
                collectLinear(scratch, l2);
                collectLinear(scratch, l3);
                collectLinear(scratch, l4);
                int minSkips = Integer.MAX_VALUE;
                for (int i = 0; i < scratch.uniqueCount; i++) {
                    long step = (long) scratch.counts[i] * (long) tickRate;
                    long rem = scratch.rems[i];
                    int safe = (int) Math.min(Integer.MAX_VALUE, (rem - 1L) / step);
                    if (safe <= 0) {
                        return 0;
                    }
                    if (safe < minSkips) {
                        minSkips = safe;
                    }
                }
                return minSkips == Integer.MAX_VALUE ? 0 : minSkips;
            } finally {
                Arrays.fill(scratch.bridges, 0, scratch.uniqueCount, null);
                scratch.uniqueCount = 0;
            }
        }
        IdentityHashMap<TickingTransitionBridge, Integer> counts = scratch.overflowMap;
        counts.clear();
        try {
            collectMap(counts, l1);
            collectMap(counts, l2);
            collectMap(counts, l3);
            collectMap(counts, l4);
            int minSkips = Integer.MAX_VALUE;
            for (var entry : counts.entrySet()) {
                long step = (long) entry.getValue().intValue() * (long) tickRate;
                long rem = entry.getKey().prts$ticksToUpdate();
                int safe = (int) Math.min(Integer.MAX_VALUE, (rem - 1L) / step);
                if (safe <= 0) {
                    return 0;
                }
                if (safe < minSkips) {
                    minSkips = safe;
                }
            }
            return minSkips == Integer.MAX_VALUE ? 0 : minSkips;
        } finally {
            counts.clear();
        }
    }

    private static void collectLinear(ScanScratch scratch, List<?> list) {
        for (int i = 0, n = list.size(); i < n; i++) {
            TickingTransitionBridge bridge = (TickingTransitionBridge) list.get(i);
            int idx = -1;
            for (int j = 0; j < scratch.uniqueCount; j++) {
                if (scratch.bridges[j] == bridge) {
                    idx = j;
                    break;
                }
            }
            if (idx >= 0) {
                scratch.counts[idx]++;
            } else {
                int pos = scratch.uniqueCount++;
                scratch.bridges[pos] = bridge;
                scratch.rems[pos] = bridge.prts$ticksToUpdate();
                scratch.counts[pos] = 1;
            }
        }
    }

    private static void collectMap(IdentityHashMap<TickingTransitionBridge, Integer> map, List<?> list) {
        for (int i = 0, n = list.size(); i < n; i++) {
            TickingTransitionBridge bridge = (TickingTransitionBridge) list.get(i);
            Integer prev = map.get(bridge);
            map.put(bridge, prev == null ? 1 : prev + 1);
        }
    }

    private static final class ScanScratch {
        final TickingTransitionBridge[] bridges = new TickingTransitionBridge[LINEAR_SCRATCH_LIMIT];
        final int[] rems = new int[LINEAR_SCRATCH_LIMIT];
        final int[] counts = new int[LINEAR_SCRATCH_LIMIT];
        int uniqueCount;
        final IdentityHashMap<TickingTransitionBridge, Integer> overflowMap = new IdentityHashMap<>(128);
    }
}
