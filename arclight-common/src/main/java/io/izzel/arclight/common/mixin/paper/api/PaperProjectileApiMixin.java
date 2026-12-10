/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.Projectile.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.Projectile.class, remap = false)
public interface PaperProjectileApiMixin {

    public default boolean hasLeftShooter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasLeftShooter(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasBeenShot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setHasBeenShot(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void hitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
