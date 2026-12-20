/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.ThrownPotionBridge;
import org.bukkit.craftbukkit.v.entity.CraftThrownPotion;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;

public final class PaperThrownPotions {

    private PaperThrownPotions() {
    }

    public static PotionMeta getPotionMeta(CraftThrownPotion potion) {
        return (PotionMeta) CraftItemStack.asBukkitCopy(potion.getHandle().getItem()).getItemMeta();
    }

    public static void setPotionMeta(CraftThrownPotion potion, PotionMeta meta) {
        ItemStack item = CraftItemStack.asBukkitCopy(potion.getHandle().getItem());
        item.setItemMeta(meta);
        potion.getHandle().setItem(CraftItemStack.asNMSCopy(item));
    }

    public static void splash(CraftThrownPotion potion) {
        ((ThrownPotionBridge) potion.getHandle()).bridge$splash();
    }
}
