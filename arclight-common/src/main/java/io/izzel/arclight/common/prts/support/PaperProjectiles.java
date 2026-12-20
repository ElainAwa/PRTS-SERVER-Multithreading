/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.ProjectileBridge;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.craftbukkit.v.entity.AbstractProjectile;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;

import java.util.UUID;

public final class PaperProjectiles {

    private PaperProjectiles() {
    }

    public static boolean hasLeftShooter(AbstractProjectile projectile) {
        return bridge(projectile).bridge$hasLeftOwner();
    }

    public static void setHasLeftShooter(AbstractProjectile projectile, boolean leftShooter) {
        bridge(projectile).bridge$setLeftOwner(leftShooter);
    }

    public static boolean hasBeenShot(AbstractProjectile projectile) {
        return bridge(projectile).bridge$hasBeenShot();
    }

    public static void setHasBeenShot(AbstractProjectile projectile, boolean beenShot) {
        bridge(projectile).bridge$setHasBeenShot(beenShot);
    }

    public static boolean canHitEntity(AbstractProjectile projectile, Entity entity) {
        return bridge(projectile).bridge$canHitEntity(((CraftEntity) entity).getHandle());
    }

    public static void hitEntity(AbstractProjectile projectile, Entity entity) {
        bridge(projectile).bridge$hitEntity(new EntityHitResult(((CraftEntity) entity).getHandle()));
    }

    public static void hitEntity(AbstractProjectile projectile, Entity entity, Vector vector) {
        bridge(projectile).bridge$hitEntity(new EntityHitResult(
            ((CraftEntity) entity).getHandle(),
            new Vec3(vector.getX(), vector.getY(), vector.getZ())
        ));
    }

    public static UUID getOwnerUniqueId(AbstractProjectile projectile) {
        return bridge(projectile).bridge$getOwnerUUID();
    }

    private static ProjectileBridge bridge(AbstractProjectile projectile) {
        return (ProjectileBridge) (Projectile) projectile.getHandle();
    }
}
