/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperJoinMessages;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

// Paper methods on org.bukkit.inventory.meta.ItemMeta.
// Custom name and lore use the stored strings. A missing custom name reads as null.
@Mixin(value = org.bukkit.inventory.meta.ItemMeta.class, remap = false)
public interface PaperItemMetaApiMixin {

    public default Component displayName() {
        ItemMeta meta = (ItemMeta) (Object) this;
        if (!meta.hasDisplayName()) {
            return null;
        }
        return PaperJoinMessages.read(meta.getDisplayName());
    }

    public default void displayName(Component name) {
        ItemMeta meta = (ItemMeta) (Object) this;
        meta.setDisplayName(name == null ? null : PaperJoinMessages.write(name));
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

    public default List<Component> lore() {
        ItemMeta meta = (ItemMeta) (Object) this;
        if (!meta.hasLore()) {
            return null;
        }
        return PaperJoinMessages.readLines(meta.getLore());
    }

    public default void lore(List<? extends Component> lore) {
        ItemMeta meta = (ItemMeta) (Object) this;
        meta.setLore(PaperJoinMessages.writeLineList(lore));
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
