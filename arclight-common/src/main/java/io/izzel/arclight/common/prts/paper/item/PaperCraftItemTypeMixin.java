/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.item;

import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.inventory.CraftItemType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Consumer;

// Paper ItemStack constructors ask ItemType to create the stack, so this method cannot call those constructors.
@Mixin(value = CraftItemType.class, remap = false)
public abstract class PaperCraftItemTypeMixin<M extends ItemMeta> {

    @Shadow
    public abstract net.minecraft.world.item.Item getHandle();

    @Overwrite
    public ItemStack createItemStack() {
        return this.createItemStack(1, null);
    }

    @Overwrite
    public ItemStack createItemStack(int amount) {
        return this.createItemStack(amount, null);
    }

    @Overwrite
    public ItemStack createItemStack(Consumer<? super M> metaConfigurator) {
        return this.createItemStack(1, metaConfigurator);
    }

    @Overwrite
    public ItemStack createItemStack(int amount, Consumer<? super M> metaConfigurator) {
        ItemStack itemStack = CraftItemStack.asNewCraftStack(this.getHandle(), amount);
        if (metaConfigurator != null) {
            ItemMeta itemMeta = itemStack.getItemMeta();
            metaConfigurator.accept((M) itemMeta);
            itemStack.setItemMeta(itemMeta);
        }
        return itemStack;
    }
}
