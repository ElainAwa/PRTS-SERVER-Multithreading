/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import java.util.function.BooleanSupplier;

/** Immutable lock-free binding between a PoiSection and the PoiManager that loaded or created it. */
public final class PoiSectionBinding {

    public record Snapshot(String worldId, long incarnation, Object managerRef,
                           BooleanSupplier identityValid) {

        public boolean bound() {
            return worldId != null;
        }

        public boolean identityValidNow() {
            return identityValid != null && identityValid.getAsBoolean();
        }
    }

    private volatile Snapshot state = new Snapshot(null, 0L, null, null);

    public Snapshot snapshot() {
        return state;
    }

    /** Lock-free check for an already-bound live manager without allocating a validator closure. */
    public boolean isBoundToLive(Object managerRef, Object expectedLevel) {
        Snapshot current = this.state;
        if (!current.bound() || current.managerRef() != managerRef) {
            return false;
        }
        if (managerRef instanceof PoiManagerIdentityBridge bridge) {
            return !bridge.bridge$isClosed() && bridge.bridge$ownerLevel() == expectedLevel;
        }
        return current.identityValidNow();
    }

    public boolean bind(String worldId, long incarnation, Object managerRef,
                        BooleanSupplier identityValid) {
        if (worldId == null || worldId.isEmpty() || incarnation <= 0L || managerRef == null
            || identityValid == null) {
            return false;
        }
        Snapshot current = this.state;
        if (current.bound()) {
            return sameLiveManager(current, worldId, incarnation, managerRef);
        }
        synchronized (this) {
            if (!state.bound()) {
                state = new Snapshot(worldId, incarnation, managerRef, identityValid);
                return true;
            }
            current = state;
        }
        return sameLiveManager(current, worldId, incarnation, managerRef);
    }

    private static boolean sameLiveManager(Snapshot current, String worldId, long incarnation,
                                           Object managerRef) {
        if (current.managerRef() != managerRef
            || !current.worldId().equals(worldId)
            || current.incarnation() != incarnation) {
            return false;
        }
        try {
            return current.identityValidNow();
        } catch (RuntimeException unavailable) {
            // A validator that cannot read its manager is not a live identity.
            return false;
        }
    }
}
