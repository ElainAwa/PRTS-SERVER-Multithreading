/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.world;

import java.util.HashMap;
import java.util.Map;

/**
 * A moon phase selected from the day count.
 */
public enum MoonPhase {
    FULL_MOON(0),
    WANING_GIBBOUS(1),
    LAST_QUARTER(2),
    WANING_CRESCENT(3),
    NEW_MOON(4),
    WAXING_CRESCENT(5),
    FIRST_QUARTER(6),
    WAXING_GIBBOUS(7);

    private final long day;
    private static final Map<Long, MoonPhase> BY_DAY = new HashMap<>();

    static {
        for (MoonPhase phase : values()) {
            BY_DAY.put(phase.day, phase);
        }
    }

    MoonPhase(long day) {
        this.day = day;
    }

    public static MoonPhase getPhase(long day) {
        return BY_DAY.get(day % 8L);
    }
}
