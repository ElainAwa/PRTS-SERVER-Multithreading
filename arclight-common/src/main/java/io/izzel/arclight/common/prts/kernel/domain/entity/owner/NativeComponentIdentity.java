/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

/** The exact identity keys a native read component uses so a component of one world incarnation,
 * object generation or logical tick can never be matched by another. A reused short entity id is
 * never part of a key; the uuid, generation and logical update tick are. */
final class NativeComponentIdentity {

    private NativeComponentIdentity() {
    }

    /** The per-tick identity of one object: world, incarnation, uuid, object generation and the
     * frozen logical update tick the read was issued for. */
    static String entityKey(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                            long generation, long updateTick) {
        return objectPrefix(worldId, worldEpoch, uuidHigh, uuidLow, generation) + updateTick;
    }

    /** The identity of the object without the logical tick, for cross-tick obligation checks: the
     * same object keeps owing until its component physically releases, across any later tick. */
    static String objectPrefix(String worldId, long worldEpoch, long uuidHigh, long uuidLow,
                               long generation) {
        return worldId + "|" + worldEpoch + "|" + uuidHigh + ":" + uuidLow + "|" + generation + "|";
    }

    static boolean matchesObject(String key, String objectPrefix) {
        return key != null && objectPrefix != null && key.startsWith(objectPrefix);
    }
}
