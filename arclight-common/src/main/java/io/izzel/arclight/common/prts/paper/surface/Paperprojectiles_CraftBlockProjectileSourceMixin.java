/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import io.izzel.arclight.common.prts.support.PaperSimpleApis;
import org.bukkit.craftbukkit.v.projectiles.CraftBlockProjectileSource;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.projectiles.CraftBlockProjectileSource.class, remap = false)
public abstract class Paperprojectiles_CraftBlockProjectileSourceMixin {

    public org.bukkit.entity.Projectile launchProjectile(
        java.lang.Class arg0,
        org.bukkit.util.Vector arg1,
        java.util.function.Consumer arg2
    ) {
        return PaperSimpleApis.launchProjectile(
            (CraftBlockProjectileSource) (Object) this,
            arg0,
            arg1,
            arg2
        );
    }
}
