/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import org.bukkit.craftbukkit.v.inventory.CraftInventory;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;

public final class PaperInventories {

    private PaperInventories() {
    }

    public static int close(CraftInventory inventory) {
        List<HumanEntity> viewers = List.copyOf(inventory.getViewers());
        viewers.forEach(HumanEntity::closeInventory);
        return viewers.size();
    }

    public static HashMap<Integer, ItemStack> removeItemAnySlot(CraftInventory inventory, ItemStack... items) {
        Preconditions.checkArgument(items != null, "items cannot be null");
        HashMap<Integer, ItemStack> leftover = new HashMap<>();
        for (int i = 0; i < items.length; i++) {
            ItemStack item = items[i];
            Preconditions.checkArgument(item != null, "ItemStack cannot be null");
            int toDelete = item.getAmount();
            while (true) {
                int first = firstAnySlot(inventory, item);
                if (first == -1) {
                    item.setAmount(toDelete);
                    leftover.put(i, item);
                    break;
                }
                ItemStack itemStack = inventory.getItem(first);
                int amount = itemStack.getAmount();
                if (amount <= toDelete) {
                    toDelete -= amount;
                    inventory.clear(first);
                } else {
                    itemStack.setAmount(amount - toDelete);
                    inventory.setItem(first, itemStack);
                    toDelete = 0;
                }
                if (toDelete <= 0) {
                    break;
                }
            }
        }
        return leftover;
    }

    private static int firstAnySlot(CraftInventory inventory, ItemStack item) {
        ItemStack filtered = CraftItemStack.asCraftCopy(item);
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] != null && filtered.isSimilar(contents[i])) {
                return i;
            }
        }
        return -1;
    }
}
