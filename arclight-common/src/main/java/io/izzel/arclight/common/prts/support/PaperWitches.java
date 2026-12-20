/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.monster.WitchBridge;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftWitch;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;

public final class PaperWitches {

    private PaperWitches() {
    }

    public static org.bukkit.inventory.ItemStack getDrinkingPotion(CraftWitch witch) {
        return CraftItemStack.asCraftMirror(witch.getHandle().getMainHandItem());
    }

    public static int getPotionUseTimeLeft(CraftWitch witch) {
        return ((WitchBridge) witch.getHandle()).bridge$getUsingTime();
    }

    public static void setPotionUseTimeLeft(CraftWitch witch, int ticks) {
        ((WitchBridge) witch.getHandle()).bridge$setUsingTime(ticks);
    }

    public static void setDrinkingPotion(CraftWitch witch, org.bukkit.inventory.ItemStack potion) {
        Preconditions.checkArgument(
            potion == null || potion.getType().isEmpty() || potion.getType() == Material.POTION,
            "must be potion, air, or null"
        );
        Witch handle = witch.getHandle();
        ItemStack nms = potion == null ? ItemStack.EMPTY : CraftItemStack.asNMSCopy(potion);
        handle.setItemSlot(EquipmentSlot.MAINHAND, nms);
        WitchBridge bridge = (WitchBridge) handle;
        bridge.bridge$setUsingTime(handle.getMainHandItem().getUseDuration(handle));
        handle.setUsingItem(true);
        if (!handle.isSilent()) {
            handle.level().playSound(
                null,
                handle.getX(),
                handle.getY(),
                handle.getZ(),
                SoundEvents.WITCH_DRINK,
                handle.getSoundSource(),
                1.0F,
                0.8F + handle.getRandom().nextFloat() * 0.4F
            );
        }
        bridge.bridge$applyDrinkModifiers();
    }
}
