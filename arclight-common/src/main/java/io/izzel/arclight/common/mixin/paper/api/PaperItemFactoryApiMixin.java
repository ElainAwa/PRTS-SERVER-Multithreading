/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.ItemFactory.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.ItemFactory.class, remap = false)
public interface PaperItemFactoryApiMixin {

    public default net.kyori.adventure.text.event.HoverEvent<net.kyori.adventure.text.event.HoverEvent.ShowItem> asHoverEvent(
            org.bukkit.inventory.ItemStack arg0, java.util.function.UnaryOperator<net.kyori.adventure.text.event.HoverEvent.ShowItem> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component displayName(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getI18NDisplayName(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack ensureServerConversions(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0, net.md_5.bungee.api.chat.BaseComponent arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0, net.md_5.bungee.api.chat.BaseComponent[] arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack enchantWithLevels(
            org.bukkit.inventory.ItemStack arg0, int arg1, boolean arg2, java.util.Random arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.ItemStack enchantWithLevels(
            org.bukkit.inventory.ItemStack arg0, int arg1, io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.enchantments.Enchantment> arg2, java.util.Random arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
