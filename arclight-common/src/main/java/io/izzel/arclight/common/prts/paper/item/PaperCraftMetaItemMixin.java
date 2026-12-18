/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.item;

import io.izzel.arclight.common.prts.paper.chat.PaperJoinMessages;
import net.kyori.adventure.text.Component;
import org.bukkit.craftbukkit.v.inventory.CraftMetaItem;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

@Mixin(value = CraftMetaItem.class, remap = false)
public abstract class PaperCraftMetaItemMixin {

    public Component displayName() {
        ItemMeta meta = (ItemMeta) (Object) this;
        if (!meta.hasDisplayName()) {
            return null;
        }
        return PaperJoinMessages.read(meta.getDisplayName());
    }

    public void displayName(Component name) {
        ((ItemMeta) (Object) this).setDisplayName(name == null ? null : PaperJoinMessages.write(name));
    }

    public List<Component> lore() {
        ItemMeta meta = (ItemMeta) (Object) this;
        if (!meta.hasLore()) {
            return null;
        }
        return PaperJoinMessages.readLines(meta.getLore());
    }

    public void lore(List<? extends Component> lore) {
        ((ItemMeta) (Object) this).setLore(PaperJoinMessages.writeLineList(lore));
    }

    public Component itemName() {
        ItemMeta meta = (ItemMeta) (Object) this;
        if (!meta.hasItemName()) {
            return null;
        }
        return PaperJoinMessages.read(meta.getItemName());
    }

    public void itemName(Component name) {
        ((ItemMeta) (Object) this).setItemName(name == null ? null : PaperJoinMessages.write(name));
    }
}
