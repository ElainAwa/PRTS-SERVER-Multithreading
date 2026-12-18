/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaItem.class, remap = false)
public abstract class Paperinventory_CraftMetaItemMixin {

    public java.util.Set getCanDestroy() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getCanPlaceOn() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getDestroyableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.md_5.bungee.api.chat.BaseComponent[] getDisplayNameComponent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List getLoreComponents() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set getPlaceableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasDamageValue() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasDestroyableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasPlaceableKeys() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanDestroy(java.util.Set arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCanPlaceOn(java.util.Set arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDestroyableKeys(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setDisplayNameComponent(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLoreComponents(java.util.List arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlaceableKeys(java.util.Collection arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
