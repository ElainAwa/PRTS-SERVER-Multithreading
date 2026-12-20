/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;

import java.util.UUID;

public interface ProjectileBridge {

    default boolean bridge$hasLeftOwner() {
        return false;
    }

    default void bridge$setLeftOwner(boolean leftOwner) {
    }

    default boolean bridge$hasBeenShot() {
        return false;
    }

    default void bridge$setHasBeenShot(boolean beenShot) {
    }

    default UUID bridge$getOwnerUUID() {
        return null;
    }

    default boolean bridge$canHitEntity(Entity entity) {
        return false;
    }

    default void bridge$hitEntity(EntityHitResult hitResult) {
    }
}
