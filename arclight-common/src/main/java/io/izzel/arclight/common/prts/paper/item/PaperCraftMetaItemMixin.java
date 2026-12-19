/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.item;

import io.izzel.arclight.common.prts.paper.adventure.PaperAdventure;
import net.kyori.adventure.text.Component;
import org.bukkit.craftbukkit.v.inventory.CraftMetaItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = CraftMetaItem.class, remap = false)
public abstract class PaperCraftMetaItemMixin {

    @Shadow
    private net.minecraft.network.chat.Component displayName;

    @Shadow
    private net.minecraft.network.chat.Component itemName;

    @Shadow
    private List<net.minecraft.network.chat.Component> lore;

    public Component displayName() {
        return PaperAdventure.toAdventure(this.displayName);
    }

    public void displayName(Component name) {
        this.displayName = PaperAdventure.toVanilla(name);
    }

    public List<Component> lore() {
        if (this.lore == null) {
            return null;
        }
        List<Component> read = new ArrayList<>(this.lore.size());
        for (net.minecraft.network.chat.Component line : this.lore) {
            read.add(PaperAdventure.toAdventure(line));
        }
        return read;
    }

    public void lore(List<? extends Component> lore) {
        if (lore == null) {
            this.lore = null;
            return;
        }
        List<net.minecraft.network.chat.Component> written = new ArrayList<>(lore.size());
        for (Component line : lore) {
            written.add(PaperAdventure.toVanilla(line));
        }
        this.lore = written;
    }

    public Component itemName() {
        return PaperAdventure.toAdventure(this.itemName);
    }

    public void itemName(Component name) {
        this.itemName = PaperAdventure.toVanilla(name);
    }
}
