/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import io.izzel.arclight.common.paper.PaperJoinMessages;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collections;
import java.util.List;
import java.util.Set;

// Paper methods on org.bukkit.inventory.ItemStack.
// Name, lore, flags, and amount use fields the stack already stores.
@Mixin(value = org.bukkit.inventory.ItemStack.class, remap = false)
public abstract class PaperItemStackApiMixin {

    public io.papermc.paper.persistence.PersistentDataContainerView getPersistentDataContainer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack withType(org.bukkit.Material arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean editMeta(java.util.function.Consumer<? super org.bukkit.inventory.meta.ItemMeta> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public <M extends org.bukkit.inventory.meta.ItemMeta> boolean editMeta(
            java.lang.Class<M> arg0, java.util.function.Consumer<? super M> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(int arg0, boolean arg1, java.util.Random arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack enchantWithLevels(
            int arg0, io.papermc.paper.registry.set.RegistryKeySet<org.bukkit.enchantments.Enchantment> arg1, java.util.Random arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.event.HoverEvent<net.kyori.adventure.text.event.HoverEvent.ShowItem> asHoverEvent(
            java.util.function.UnaryOperator<net.kyori.adventure.text.event.HoverEvent.ShowItem> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public Component displayName() {
        ItemStack stack = (ItemStack) (Object) this;
        if (!stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (!meta.hasDisplayName()) {
            return null;
        }
        return PaperJoinMessages.read(meta.getDisplayName());
    }

    public org.bukkit.inventory.ItemStack ensureServerConversions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte[] serializeAsBytes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getI18NDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxItemUseDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxItemUseDuration(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ItemStack asOne() {
        return this.asQuantity(1);
    }

    public ItemStack asQuantity(int amount) {
        ItemStack copy = ((ItemStack) (Object) this).clone();
        copy.setAmount(amount);
        return copy;
    }

    public ItemStack add() {
        return this.add(1);
    }

    public ItemStack add(int amount) {
        ItemStack stack = (ItemStack) (Object) this;
        stack.setAmount(Math.min(stack.getMaxStackSize(), stack.getAmount() + amount));
        return stack;
    }

    public ItemStack subtract() {
        return this.subtract(1);
    }

    public ItemStack subtract(int amount) {
        ItemStack stack = (ItemStack) (Object) this;
        stack.setAmount(Math.max(0, stack.getAmount() - amount));
        return stack;
    }

    public List<String> getLore() {
        ItemStack stack = (ItemStack) (Object) this;
        if (!stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (!meta.hasLore()) {
            return null;
        }
        return meta.getLore();
    }

    public List<Component> lore() {
        ItemStack stack = (ItemStack) (Object) this;
        if (!stack.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = stack.getItemMeta();
        if (!meta.hasLore()) {
            return null;
        }
        return PaperJoinMessages.readLines(meta.getLore());
    }

    public void setLore(List<String> lore) {
        ItemMeta meta = this.metaOrThrow("Cannot set lore on ");
        meta.setLore(lore);
        ((ItemStack) (Object) this).setItemMeta(meta);
    }

    public void lore(List<? extends Component> lore) {
        ItemMeta meta = this.metaOrThrow("Cannot set lore on ");
        meta.setLore(PaperJoinMessages.writeLineList(lore));
        ((ItemStack) (Object) this).setItemMeta(meta);
    }

    public void addItemFlags(ItemFlag... flags) {
        ItemMeta meta = this.metaOrThrow("Cannot add flags on ");
        meta.addItemFlags(flags);
        ((ItemStack) (Object) this).setItemMeta(meta);
    }

    public void removeItemFlags(ItemFlag... flags) {
        ItemMeta meta = this.metaOrThrow("Cannot remove flags on ");
        meta.removeItemFlags(flags);
        ((ItemStack) (Object) this).setItemMeta(meta);
    }

    public Set<ItemFlag> getItemFlags() {
        ItemMeta meta = ((ItemStack) (Object) this).getItemMeta();
        if (meta == null) {
            return Collections.emptySet();
        }
        return meta.getItemFlags();
    }

    public boolean hasItemFlag(ItemFlag flag) {
        ItemMeta meta = ((ItemStack) (Object) this).getItemMeta();
        return meta != null && meta.hasItemFlag(flag);
    }

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.inventory.ItemRarity getRarity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRepairableBy(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean canRepair(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack damage(int arg0, org.bukkit.entity.LivingEntity arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private ItemMeta metaOrThrow(String message) {
        ItemStack stack = (ItemStack) (Object) this;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            throw new IllegalStateException(message + stack.getType());
        }
        return meta;
    }

    public java.util.List<net.kyori.adventure.text.Component> computeTooltipLines(
            io.papermc.paper.inventory.tooltip.TooltipContext arg0, org.bukkit.entity.Player arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
