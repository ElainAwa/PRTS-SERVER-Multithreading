/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.modcompat;

/** Execution domains and concurrency tiers for third-party mod and plugin compatibility scheduling. */
public final class ModDomain {

    public enum Kind {
        BLOCK_ENTITY,
        SCHEDULED_TICK,
        RANDOM_TICK,
        ENTITY,
        CENTRAL_HUB
    }

    public enum Tier {
        L0_MAIN,
        L1_LANE,
        L1_5_TOPOLOGY,
        L2_REGION;

        public Tier demote() {
            return switch (this) {
                case L2_REGION -> L1_5_TOPOLOGY;
                case L1_5_TOPOLOGY -> L1_LANE;
                case L1_LANE, L0_MAIN -> L0_MAIN;
            };
        }

        public boolean allowsParallelWave() {
            return this != L0_MAIN;
        }
    }

    private ModDomain() {
    }
}
