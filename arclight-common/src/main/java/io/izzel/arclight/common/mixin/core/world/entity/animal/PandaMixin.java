package io.izzel.arclight.common.mixin.core.world.entity.animal;

import io.izzel.arclight.common.bridge.core.world.entity.animal.PandaBridge;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Predicate;

@Mixin(Panda.class)
public abstract class PandaMixin extends AnimalMixin implements PandaBridge {

    @Shadow @Final static Predicate<ItemEntity> PANDA_ITEMS;

    @Shadow
    private int getEatCounter() {
        throw new AssertionError();
    }

    @Shadow
    private void setEatCounter(int ticks) {
        throw new AssertionError();
    }

    @Override
    public int bridge$getEatCounter() {
        return this.getEatCounter();
    }

    @Override
    public void bridge$setEatCounter(int ticks) {
        this.setEatCounter(ticks);
    }

    /**
     * @author IzzelAliz
     * @reason
     */
    @Overwrite
    protected void pickUpItem(ItemEntity itemEntity) {
        boolean cancel = this.getItemBySlot(EquipmentSlot.MAINHAND).isEmpty() && PANDA_ITEMS.test(itemEntity);
        if (!CraftEventFactory.callEntityPickupItemEvent((Panda) (Object) this, itemEntity, 0, cancel).isCancelled()) {
            ItemStack itemstack = itemEntity.getItem();
            this.setItemSlot(EquipmentSlot.MAINHAND, itemstack);
            this.handDropChances[EquipmentSlot.MAINHAND.getIndex()] = 2.0F;
            this.take(itemEntity, itemstack.getCount());
            this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PICKUP);
            itemEntity.discard();
        }

    }
}
