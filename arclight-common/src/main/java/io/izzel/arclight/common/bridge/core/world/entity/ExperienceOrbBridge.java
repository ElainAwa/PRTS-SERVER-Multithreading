/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity;

public interface ExperienceOrbBridge {

    default int bridge$getCount() {
        return 1;
    }

    default void bridge$setCount(int count) {
    }

    default java.util.UUID bridge$getSourceEntityId() {
        return null;
    }

    default void bridge$setSourceEntityId(java.util.UUID sourceEntityId) {
    }

    default java.util.UUID bridge$getTriggerEntityId() {
        return null;
    }

    default void bridge$setTriggerEntityId(java.util.UUID triggerEntityId) {
    }

    default org.bukkit.entity.ExperienceOrb.SpawnReason bridge$getSpawnReason() {
        return org.bukkit.entity.ExperienceOrb.SpawnReason.UNKNOWN;
    }

    default void bridge$setSpawnReason(org.bukkit.entity.ExperienceOrb.SpawnReason spawnReason) {
    }
}
