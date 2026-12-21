/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.entity;

import io.izzel.arclight.common.prts.papersupport.PaperEntityMiscHelpers;
import org.bukkit.craftbukkit.v.entity.AbstractProjectile;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.entity.AbstractProjectile.class, remap = false)
public abstract class Paperentity_AbstractProjectileMixin {

    private AbstractProjectile self() {
        return (AbstractProjectile) (Object) this;
    }

    public boolean canHitEntity(org.bukkit.entity.Entity arg0) {
        return PaperEntityMiscHelpers.Projectiles.canHitEntity(this.self(), arg0);
    }

    public java.util.UUID getOwnerUniqueId() {
        return PaperEntityMiscHelpers.Projectiles.getOwnerUniqueId(this.self());
    }

    public boolean hasBeenShot() {
        return PaperEntityMiscHelpers.Projectiles.hasBeenShot(this.self());
    }

    public boolean hasLeftShooter() {
        return PaperEntityMiscHelpers.Projectiles.hasLeftShooter(this.self());
    }

    public void hitEntity(org.bukkit.entity.Entity arg0) {
        PaperEntityMiscHelpers.Projectiles.hitEntity(this.self(), arg0);
    }

    public void hitEntity(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        PaperEntityMiscHelpers.Projectiles.hitEntity(this.self(), arg0, arg1);
    }

    public void setHasBeenShot(boolean arg0) {
        PaperEntityMiscHelpers.Projectiles.setHasBeenShot(this.self(), arg0);
    }

    public void setHasLeftShooter(boolean arg0) {
        PaperEntityMiscHelpers.Projectiles.setHasLeftShooter(this.self(), arg0);
    }
}
