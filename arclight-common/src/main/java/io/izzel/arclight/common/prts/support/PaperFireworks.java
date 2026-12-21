/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.FireworkRocketEntityBridge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.bukkit.craftbukkit.v.entity.CraftFirework;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.inventory.meta.FireworkMeta;

public final class PaperFireworks {

    private PaperFireworks() {
    }

    public static org.bukkit.inventory.ItemStack getItem(CraftFirework firework) {
        return CraftItemStack.asBukkitCopy(firework.getHandle().getItem());
    }

    public static void setItem(CraftFirework firework, org.bukkit.inventory.ItemStack itemStack) {
        FireworkMeta meta = firework.getFireworkMeta();
        ItemStack nmsItem = itemStack == null
            ? new ItemStack(Items.FIREWORK_ROCKET)
            : CraftItemStack.asNMSCopy(itemStack);
        FireworkRocketEntityBridge bridge = (FireworkRocketEntityBridge) firework.getHandle();
        bridge.bridge$setFireworkItem(nmsItem);
        ItemStack item = firework.getHandle().getItem();
        CraftItemStack.setItemMeta(item, meta);
        bridge.bridge$setFireworkItem(item);
    }

    public static java.util.UUID getSpawningEntity(CraftFirework firework) {
        return ((FireworkRocketEntityBridge) firework.getHandle()).bridge$getSpawningEntity();
    }

    public static int getTicksFlown(CraftFirework firework) {
        return firework.getLife();
    }

    public static void setTicksFlown(CraftFirework firework, int ticks) {
        firework.setLife(ticks);
    }

    public static int getTicksToDetonate(CraftFirework firework) {
        return firework.getMaxLife();
    }

    public static void setTicksToDetonate(CraftFirework firework, int ticks) {
        firework.setMaxLife(ticks);
    }
}
