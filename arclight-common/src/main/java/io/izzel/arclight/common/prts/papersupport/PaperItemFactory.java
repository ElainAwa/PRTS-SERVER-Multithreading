/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.papermc.paper.registry.set.RegistryKeySet;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.event.HoverEvent;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Content;
import net.md_5.bungee.api.chat.hover.content.Entity;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.v.CraftServer;
import org.bukkit.craftbukkit.v.enchantments.CraftEnchantment;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.util.RandomSourceWrapper;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.function.UnaryOperator;

public final class PaperItemFactory {

    private PaperItemFactory() {
    }

    public static HoverEvent<HoverEvent.ShowItem> asHoverEvent(
            ItemStack item,
            UnaryOperator<HoverEvent.ShowItem> operator
    ) {
        net.minecraft.world.item.ItemStack nms = CraftItemStack.asNMSCopy(item);
        String nbt = nms.isEmpty() ? null : nms.save(server().registryAccess()).toString();
        HoverEvent.ShowItem showItem = nbt == null
            ? HoverEvent.ShowItem.showItem(item.getType().getKey(), item.getAmount())
            : HoverEvent.ShowItem.showItem(
                item.getType().getKey(),
                item.getAmount(),
                BinaryTagHolder.binaryTagHolder(nbt)
            );
        return HoverEvent.showItem(operator.apply(showItem));
    }

    public static ItemStack enchantWithLevels(ItemStack itemStack, int levels, boolean allowTreasure, Random random) {
        Optional<HolderSet.Named<net.minecraft.world.item.enchantment.Enchantment>> possible = allowTreasure
            ? Optional.empty()
            : server().registryAccess()
                .registryOrThrow(Registries.ENCHANTMENT)
                .getTag(EnchantmentTags.IN_ENCHANTING_TABLE);
        return enchant(itemStack, levels, possible, random);
    }

    public static ItemStack enchantWithLevels(
            ItemStack itemStack,
            int levels,
            RegistryKeySet<Enchantment> keySet,
            Random random
    ) {
        List<Holder<net.minecraft.world.item.enchantment.Enchantment>> holders = new ArrayList<>();
        for (Enchantment enchantment : keySet.resolve(org.bukkit.Registry.ENCHANTMENT)) {
            holders.add(CraftEnchantment.bukkitToMinecraftHolder(enchantment));
        }
        return enchant(itemStack, levels, Optional.of(HolderSet.direct(holders)), random);
    }

    public static ItemStack ensureServerConversions(ItemStack item) {
        return CraftItemStack.asCraftMirror(CraftItemStack.asNMSCopy(item));
    }

    public static String getI18NDisplayName(ItemStack item) {
        net.minecraft.world.item.ItemStack nms = CraftItemStack.asNMSCopy(item);
        return nms != null ? nms.getItem().getName(nms).getString() : null;
    }

    public static Content hoverContentOf(org.bukkit.entity.Entity entity) {
        String customName = entity.getCustomName();
        BaseComponent name = customName == null || customName.isBlank() ? null : new TextComponent(customName);
        return hoverContentOf(entity, name);
    }

    public static Content hoverContentOf(org.bukkit.entity.Entity entity, String customName) {
        return hoverContentOf(
            entity,
            customName == null || customName.isBlank() ? null : new TextComponent(customName)
        );
    }

    public static Content hoverContentOf(org.bukkit.entity.Entity entity, BaseComponent customName) {
        return new Entity(entity.getType().getKey().toString(), entity.getUniqueId().toString(), customName);
    }

    public static Content hoverContentOf(org.bukkit.entity.Entity entity, BaseComponent[] customName) {
        return hoverContentOf(entity, new TextComponent(customName));
    }

    private static ItemStack enchant(
            ItemStack itemStack,
            int levels,
            Optional<? extends HolderSet<net.minecraft.world.item.enchantment.Enchantment>> possible,
            Random random
    ) {
        Preconditions.checkArgument(itemStack != null, "Argument 'itemStack' must not be null");
        Preconditions.checkArgument(!itemStack.isEmpty(), "Argument 'itemStack' cannot be empty");
        Preconditions.checkArgument(random != null, "Argument 'random' must not be null");
        net.minecraft.world.item.ItemStack internal = CraftItemStack.asNMSCopy(itemStack);
        if (internal.isEnchanted()) {
            internal.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        }
        return CraftItemStack.asCraftMirror(EnchantmentHelper.enchantItem(
            new RandomSourceWrapper(random),
            internal,
            levels,
            server().registryAccess(),
            possible
        ));
    }

    private static MinecraftServer server() {
        return ((CraftServer) Bukkit.getServer()).getServer();
    }
}
