/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperProjectiles;
import org.bukkit.craftbukkit.v.entity.AbstractProjectile;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.AbstractProjectile.class, remap = false)
public abstract class Paperentity_AbstractProjectileMixin {

    private AbstractProjectile self() {
        return (AbstractProjectile) (Object) this;
    }

    public boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        return PaperProjectiles.canHitEntity(this.self(), arg0);
    }

    public java.util.UUID getOwnerUniqueId() {
        return PaperProjectiles.getOwnerUniqueId(this.self());
    }

    public boolean hasBeenShot() {
        return PaperProjectiles.hasBeenShot(this.self());
    }

    public boolean hasLeftShooter() {
        return PaperProjectiles.hasLeftShooter(this.self());
    }

    public void hitEntity(org.bukkit.entity.Entity arg0) {
        PaperProjectiles.hitEntity(this.self(), arg0);
    }

    public void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        PaperProjectiles.hitEntity(this.self(), arg0, arg1);
    }

    public void setHasBeenShot(boolean arg0) {
        PaperProjectiles.setHasBeenShot(this.self(), arg0);
    }

    public void setHasLeftShooter(boolean arg0) {
        PaperProjectiles.setHasLeftShooter(this.self(), arg0);
    }
}
