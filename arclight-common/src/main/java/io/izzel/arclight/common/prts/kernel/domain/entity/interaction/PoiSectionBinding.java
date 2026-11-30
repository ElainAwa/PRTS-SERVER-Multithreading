/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.interaction;

import java.util.function.BooleanSupplier;

/**
 * The actual manager one point-of-interest section belongs to, bound once from the manager that
 * created or loaded it. The whole binding is one immutable snapshot replaced under the lock. A bind
 * requires a real world, a positive incarnation, a non-null manager reference and validator. A
 * rebind is accepted only for the same manager reference, the same world and incarnation, and only
 * while that manager's live validator still holds; the same world and incarnation under another
 * manager, or a closed/replaced manager, is refused instead of silently returning true. The
 * validator can read the manager's own synchronized state, so it is always called outside this
 * binding's lock: the snapshot is taken, the live check runs, and only then is a coherent install
 * compared under the lock.
 */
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

    private Snapshot state = new Snapshot(null, 0L, null, null);

    public Snapshot snapshot() {
        synchronized (this) {
            return state;
        }
    }

    public boolean bind(String worldId, long incarnation, Object managerRef,
                        BooleanSupplier identityValid) {
        if (worldId == null || worldId.isEmpty() || incarnation <= 0L || managerRef == null
            || identityValid == null) {
            return false;
        }
        Snapshot current = snapshot();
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
        // Another caller installed a binding first: validate it outside the lock.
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
