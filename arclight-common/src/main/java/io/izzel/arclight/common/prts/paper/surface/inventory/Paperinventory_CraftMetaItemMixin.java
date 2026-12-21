/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperItemMetas;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.chat.Component;
import org.bukkit.craftbukkit.v.inventory.CraftMetaItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.Set;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaItem.class, remap = false)
public abstract class Paperinventory_CraftMetaItemMixin {

    @Shadow
    private Component displayName;

    @Shadow
    private List<Component> lore;

    @Shadow
    private int damage;

    @Shadow
    protected DataComponentPatch.Builder unhandledTags;

    @Shadow
    private Set<DataComponentType<?>> removedTags;

    private CraftMetaItem self() {
        return (CraftMetaItem) (Object) this;
    }

    public java.util.Set getCanDestroy() {
        return PaperItemMetas.getCanDestroy(this.unhandledTags);
    }

    public java.util.Set getCanPlaceOn() {
        return PaperItemMetas.getCanPlaceOn(this.unhandledTags);
    }

    public java.util.Set getDestroyableKeys() {
        return PaperItemMetas.getDestroyableKeys(this.unhandledTags);
    }

    public net.md_5.bungee.api.chat.BaseComponent[] getDisplayNameComponent() {
        return PaperItemMetas.displayNameComponent(this.displayName);
    }

    public java.util.List getLoreComponents() {
        return PaperItemMetas.loreComponents(this.lore);
    }

    public java.util.Set getPlaceableKeys() {
        return PaperItemMetas.getPlaceableKeys(this.unhandledTags);
    }

    public boolean hasDamageValue() {
        return PaperItemMetas.hasDamageValue(this.damage);
    }

    public boolean hasDestroyableKeys() {
        return PaperItemMetas.hasDestroyableKeys(this.unhandledTags);
    }

    public boolean hasPlaceableKeys() {
        return PaperItemMetas.hasPlaceableKeys(this.unhandledTags);
    }

    public void resetDamage() {
        this.self().setDamage(0);
    }

    public void setCanDestroy(java.util.Set arg0) {
        PaperItemMetas.setCanDestroy(this.unhandledTags, this.removedTags, arg0);
    }

    public void setCanPlaceOn(java.util.Set arg0) {
        PaperItemMetas.setCanPlaceOn(this.unhandledTags, this.removedTags, arg0);
    }

    public void setDestroyableKeys(java.util.Collection arg0) {
        PaperItemMetas.setDestroyableKeys(this.unhandledTags, this.removedTags, arg0);
    }

    public void setDisplayNameComponent(net.md_5.bungee.api.chat.BaseComponent[] arg0) {
        this.displayName = PaperItemMetas.displayNameFromComponents(arg0);
    }

    public void setLoreComponents(java.util.List arg0) {
        this.lore = PaperItemMetas.loreFromComponents(arg0);
    }

    public void setPlaceableKeys(java.util.Collection arg0) {
        PaperItemMetas.setPlaceableKeys(this.unhandledTags, this.removedTags, arg0);
    }
}
