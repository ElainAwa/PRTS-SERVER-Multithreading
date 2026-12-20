/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.projectile.AbstractArrowBridge;
import org.bukkit.Sound;
import org.bukkit.craftbukkit.v.CraftSound;
import org.bukkit.craftbukkit.v.entity.CraftAbstractArrow;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;
import org.bukkit.projectiles.ProjectileSource;

public final class PaperArrows {

    private PaperArrows() {
    }

    public static ItemStack getItemStack(CraftAbstractArrow arrow) {
        return CraftItemStack.asCraftMirror(arrow.getHandle().getPickupItemStackOrigin());
    }

    public static void setItemStack(CraftAbstractArrow arrow, ItemStack stack) {
        Preconditions.checkArgument(stack != null, "ItemStack cannot be null");
        arrow.setItem(stack);
    }

    public static void setLifetimeTicks(CraftAbstractArrow arrow, int ticks) {
        ((AbstractArrowBridge) arrow.getHandle()).bridge$setLife(ticks);
    }

    public static int getLifetimeTicks(CraftAbstractArrow arrow) {
        return ((AbstractArrowBridge) arrow.getHandle()).bridge$getLife();
    }

    public static Sound getHitSound(CraftAbstractArrow arrow) {
        return CraftSound.minecraftToBukkit(((AbstractArrowBridge) arrow.getHandle()).bridge$getSoundEvent());
    }

    public static void setHitSound(CraftAbstractArrow arrow, Sound sound) {
        arrow.getHandle().setSoundEvent(CraftSound.bukkitToMinecraft(sound));
    }

    public static void setShooter(CraftAbstractArrow arrow, ProjectileSource shooter, boolean resetPickupStatus) {
        if (shooter instanceof CraftEntity craftEntity) {
            arrow.getHandle().setOwner(craftEntity.getHandle());
        } else {
            arrow.getHandle().setOwner(null);
        }
        ((EntityBridge) arrow.getHandle()).bridge$setProjectileSource(shooter);
    }
}
