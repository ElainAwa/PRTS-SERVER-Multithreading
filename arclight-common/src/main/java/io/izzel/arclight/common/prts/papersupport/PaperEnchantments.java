/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.registry.RegistryKey;
import io.papermc.paper.registry.set.RegistryKeySet;
import io.papermc.paper.registry.set.RegistrySet;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.Item;
import org.bukkit.craftbukkit.v.CraftEquipmentSlot;
import org.bukkit.craftbukkit.v.CraftRegistry;
import org.bukkit.craftbukkit.v.enchantments.CraftEnchantment;
import org.bukkit.craftbukkit.v.inventory.CraftItemType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentWrapper;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class PaperEnchantments {

    private PaperEnchantments() {
    }

    public static net.kyori.adventure.text.Component description(Enchantment enchantment) {
        return PaperAdventure.toAdventure(handle(enchantment).description());
    }

    public static net.kyori.adventure.text.Component displayName(Enchantment enchantment, int level) {
        return PaperAdventure.toAdventure(
            net.minecraft.world.item.enchantment.Enchantment.getFullname(holder(enchantment), level)
        );
    }

    public static Set<EquipmentSlotGroup> getActiveSlotGroups(Enchantment enchantment) {
        Set<EquipmentSlotGroup> slots = new HashSet<>();
        for (net.minecraft.world.entity.EquipmentSlotGroup slot : handle(enchantment).definition().slots()) {
            slots.add(CraftEquipmentSlot.getSlot(slot));
        }
        return slots;
    }

    public static int getAnvilCost(Enchantment enchantment) {
        return handle(enchantment).getAnvilCost();
    }

    public static RegistryKeySet<Enchantment> getExclusiveWith(Enchantment enchantment) {
        return enchantmentKeys(handle(enchantment).exclusiveSet());
    }

    public static int getMaxModifiedCost(Enchantment enchantment, int level) {
        return handle(enchantment).getMaxCost(level);
    }

    public static int getMinModifiedCost(Enchantment enchantment, int level) {
        return handle(enchantment).getMinCost(level);
    }

    public static RegistryKeySet<ItemType> getPrimaryItems(Enchantment enchantment) {
        return handle(enchantment).definition().primaryItems().map(PaperEnchantments::itemKeys).orElse(null);
    }

    public static RegistryKeySet<ItemType> getSupportedItems(Enchantment enchantment) {
        return itemKeys(handle(enchantment).getSupportedItems());
    }

    public static int getWeight(Enchantment enchantment) {
        return handle(enchantment).getWeight();
    }

    public static boolean isDiscoverable(Enchantment enchantment) {
        Holder<net.minecraft.world.item.enchantment.Enchantment> holder = holder(enchantment);
        return holder.is(EnchantmentTags.IN_ENCHANTING_TABLE)
            || holder.is(EnchantmentTags.ON_RANDOM_LOOT)
            || holder.is(EnchantmentTags.ON_MOB_SPAWN_EQUIPMENT)
            || holder.is(EnchantmentTags.TRADEABLE)
            || holder.is(EnchantmentTags.ON_TRADED_EQUIPMENT);
    }

    public static boolean isTradeable(Enchantment enchantment) {
        return holder(enchantment).is(EnchantmentTags.TRADEABLE);
    }

    public static String translationKey(Enchantment enchantment) {
        if (!(handle(enchantment).description().getContents() instanceof TranslatableContents contents)) {
            throw new UnsupportedOperationException("Description isn't translatable!");
        }
        return contents.getKey();
    }

    private static net.minecraft.world.item.enchantment.Enchantment handle(Enchantment enchantment) {
        return holder(enchantment).value();
    }

    private static Holder<net.minecraft.world.item.enchantment.Enchantment> holder(Enchantment enchantment) {
        Enchantment resolved = enchantment;
        if (resolved instanceof EnchantmentWrapper wrapper) {
            resolved = wrapper.getEnchantment();
        }
        if (resolved instanceof CraftEnchantment) {
            return CraftEnchantment.bukkitToMinecraftHolder(resolved);
        }
        return CraftRegistry.bukkitToMinecraftHolder(resolved, Registries.ENCHANTMENT);
    }

    private static RegistryKeySet<ItemType> itemKeys(HolderSet<Item> holders) {
        List<ItemType> items = new ArrayList<>();
        holders.forEach(holder -> items.add(CraftItemType.minecraftToBukkitNew(holder.value())));
        return RegistrySet.keySetFromValues(RegistryKey.ITEM, items);
    }

    private static RegistryKeySet<Enchantment> enchantmentKeys(
            HolderSet<net.minecraft.world.item.enchantment.Enchantment> holders
    ) {
        List<Enchantment> enchantments = new ArrayList<>();
        holders.forEach(holder -> enchantments.add(CraftEnchantment.minecraftToBukkit(holder.value())));
        return RegistrySet.keySetFromValues(RegistryKey.ENCHANTMENT, enchantments);
    }
}
