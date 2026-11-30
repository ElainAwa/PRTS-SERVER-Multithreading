/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import io.izzel.arclight.common.prts.kernel.decision.EventAdmission;
import io.izzel.arclight.common.prts.kernel.decision.EventChainAdmission;

import java.util.concurrent.atomic.AtomicBoolean;

/** The FULL admission gate: a row chain with a listener that is not declared owner-sync refuses
 * FULL for the process instead of silently mixing owner and host rows. The COMPAT path stays
 * available; this gate only decides whether the owner phase may run at all. */
public final class OwnerFullGate {

    private static final AtomicBoolean REFUSAL_LOGGED = new AtomicBoolean();

    private OwnerFullGate() {
    }

    /** Whether the owner phase may run with this declaration: every row chain empty or fully
     * owner-sync. False means the process keeps the legacy host path for every entity. */
    public static boolean fullEnabled(EventAdmission admission) {
        boolean admitted = EventChainAdmission.rowAdmissible(admission);
        if (!admitted && REFUSAL_LOGGED.compareAndSet(false, true)
            && ServerThreadOwnerPhase.trace()) {
            System.out.println("[PRTS] owner-full refused reason=unknown-listener");
        }
        return admitted;
    }
}
