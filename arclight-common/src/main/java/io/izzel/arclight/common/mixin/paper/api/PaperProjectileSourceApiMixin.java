/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.projectiles.ProjectileSource.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.projectiles.ProjectileSource.class, remap = false)
public interface PaperProjectileSourceApiMixin {

    public default <T extends org.bukkit.entity.Projectile> T launchProjectile(
            java.lang.Class<? extends T> arg0, org.bukkit.util.Vector arg1, java.util.function.Consumer<? super T> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
