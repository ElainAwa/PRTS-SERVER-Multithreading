package io.izzel.arclight.common.mixin.bukkit;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.bukkit.CraftItemStackBridge;
import io.izzel.arclight.common.bridge.core.world.item.ItemStackBridge;
import io.papermc.paper.persistence.PersistentDataContainerView;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Material;
import org.bukkit.craftbukkit.v.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.v.inventory.CraftItemStack;
import org.bukkit.craftbukkit.v.inventory.CraftItemType;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataContainer;
import org.bukkit.craftbukkit.v.persistence.CraftPersistentDataTypeRegistry;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.meta.ItemMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = CraftItemStack.class, remap = false)
public abstract class CraftItemStackMixin extends org.bukkit.inventory.ItemStack implements CraftItemStackBridge {

    // @formatter:off
    @Shadow ItemStack handle;
    @Shadow public abstract Material getType();
    @Shadow public abstract short getDurability();
    @Shadow public abstract boolean hasItemMeta();
    // @formatter:on

    /**
     * @author InitAuther97
     * @reason reduce CraftItemType#bukkitToMinecraft call usage.
     */
    @Overwrite
    public void setType(Material type) {
        if (this.getType() != type) {
            if (type == Material.AIR) {
                this.handle = null;
            } else {
                final var craftType = CraftItemType.bukkitToMinecraft(type);
                if (craftType == null) {
                    this.handle = null;
                } else if (this.handle == null) {
                    this.handle = new net.minecraft.world.item.ItemStack(craftType, 1);
                } else {
                    ((ItemStackBridge)(Object) this.handle).arclight$setItem(craftType);
                    if (this.hasItemMeta()) {
                        CraftItemStack.setItemMeta(this.handle, CraftItemStack.getItemMeta(this.handle));
                    }
                }
            }

            this.setData(null);
        }
    }

    // Paper ItemStack.clone copies craftDelegate. CraftItemStack leaves that field null, so clone
    // has to copy this object without calling ItemStack.clone.
    @Overwrite
    public CraftItemStack clone() {
        try {
            CraftItemStack copy = (CraftItemStack) ((ItemStackCloneMixin) (Object) this).arclight$objectClone();
            if (this.handle != null) {
                ((CraftItemStackMixin) (Object) copy).handle = this.handle.copy();
            }
            return copy;
        } catch (CloneNotSupportedException exception) {
            throw new IllegalStateException("Unable to clone CraftItemStack", exception);
        }
    }

    // Paper ItemStack.isEmpty reads craftDelegate, which CraftItemStack does not set.
    public boolean isEmpty() {
        return this.handle == null || this.handle.isEmpty();
    }

    @Unique
    private static final CraftPersistentDataTypeRegistry PRTS_EMPTY_PDC_REGISTRY = new CraftPersistentDataTypeRegistry();

    // Paper ItemStack delegates equals/hashCode/withType/getMaxItemUseDuration/getPersistentDataContainer
    // to craftDelegate, which CraftItemStack leaves null; implement them directly on CraftItemStack.
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof org.bukkit.inventory.ItemStack stack)) {
            return false;
        }
        return this.getAmount() == stack.getAmount() && this.isSimilar(stack);
    }

    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * 31 + this.getType().hashCode();
        hash = hash * 31 + this.getAmount();
        hash = hash * 31 + (this.getDurability() & 0xffff);
        hash = hash * 31 + (this.hasItemMeta() ? this.getItemMeta().hashCode() : 0);
        return hash;
    }

    @Override
    public org.bukkit.inventory.ItemStack withType(Material type) {
        Preconditions.checkArgument(type != null, "type cannot be null");
        Preconditions.checkArgument(type.isItem(), "type must be an item");
        CraftItemStack copy = this.clone();
        copy.setType(type);
        return copy;
    }

    @Override
    public int getMaxItemUseDuration(LivingEntity entity) {
        if (this.handle == null || this.handle.isEmpty()) {
            return 0;
        }
        net.minecraft.world.entity.LivingEntity nms = entity instanceof CraftLivingEntity craftLiving
            ? craftLiving.getHandle() : null;
        return this.handle.getUseDuration(nms);
    }

    @Override
    public PersistentDataContainerView getPersistentDataContainer() {
        ItemMeta meta = this.getItemMeta();
        return meta != null ? meta.getPersistentDataContainer() : new CraftPersistentDataContainer(PRTS_EMPTY_PDC_REGISTRY);
    }

    @Unique
    private ItemEntity arclight$itemEntity;

    @Override
    public void arclight$setItemEntity(ItemEntity entity) {
        arclight$itemEntity = entity;
    }

    @Override
    public ItemEntity arclight$getItemEntity() {
        if (arclight$itemEntity != null && this.handle != null && !this.handle.isEmpty()) {
            arclight$itemEntity.setItem(this.handle);
        }
        return arclight$itemEntity;
    }

    @Override
    public ItemStack bridge$getHandle() {
        return this.handle;
    }
}
