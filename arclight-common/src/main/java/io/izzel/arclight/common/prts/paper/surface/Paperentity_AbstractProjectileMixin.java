/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.AbstractProjectile.class, remap = false)
public abstract class Paperentity_AbstractProjectileMixin {

    public boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.UUID getOwnerUniqueId() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasBeenShot() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasLeftShooter() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void hitEntity(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasBeenShot(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHasLeftShooter(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
