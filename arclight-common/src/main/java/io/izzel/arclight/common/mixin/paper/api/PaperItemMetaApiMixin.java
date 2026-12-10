/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.ItemMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.ItemMeta.class, remap = false)
public interface PaperItemMetaApiMixin {

    public default net.kyori.adventure.text.Component displayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void displayName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.md_5.bungee.api.chat.BaseComponent[] getDisplayNameComponent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDisplayNameComponent(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component itemName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void itemName(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<net.kyori.adventure.text.Component> lore() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void lore(java.util.List<? extends net.kyori.adventure.text.Component> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<net.md_5.bungee.api.chat.BaseComponent[]> getLoreComponents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setLoreComponents(java.util.List<net.md_5.bungee.api.chat.BaseComponent[]> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.Material> getCanDestroy() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanDestroy(java.util.Set<org.bukkit.Material> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<org.bukkit.Material> getCanPlaceOn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setCanPlaceOn(java.util.Set<org.bukkit.Material> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<com.destroystokyo.paper.Namespaced> getDestroyableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setDestroyableKeys(java.util.Collection<com.destroystokyo.paper.Namespaced> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.Set<com.destroystokyo.paper.Namespaced> getPlaceableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPlaceableKeys(java.util.Collection<com.destroystokyo.paper.Namespaced> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasPlaceableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean hasDestroyableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
