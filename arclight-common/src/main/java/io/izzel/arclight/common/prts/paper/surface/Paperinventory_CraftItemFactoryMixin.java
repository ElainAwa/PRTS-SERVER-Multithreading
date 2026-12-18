/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftItemFactory.class, remap = false)
public abstract class Paperinventory_CraftItemFactoryMixin {

    public net.kyori.adventure.text.event.HoverEvent asHoverEvent(
            org.bukkit.inventory.ItemStack arg0,
            java.util.function.UnaryOperator arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(
            org.bukkit.inventory.ItemStack arg0,
            int arg1,
            io.papermc.paper.registry.set.RegistryKeySet arg2,
            java.util.Random arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(
            org.bukkit.inventory.ItemStack arg0,
            int arg1,
            boolean arg2,
            java.util.Random arg3
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack ensureServerConversions(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getI18NDisplayName(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(org.bukkit.entity.Entity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0,
            java.lang.String arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0,
            net.md_5.bungee.api.chat.BaseComponent arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(
            org.bukkit.entity.Entity arg0,
            net.md_5.bungee.api.chat.BaseComponent[] arg1
    ) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.hover.content.Content hoverContentOf(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
