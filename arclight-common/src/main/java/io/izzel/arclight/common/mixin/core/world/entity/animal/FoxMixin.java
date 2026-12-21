package io.izzel.arclight.common.mixin.core.world.entity.animal;

import io.izzel.arclight.common.bridge.core.world.entity.animal.FoxBridge;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(Fox.class)
public abstract class FoxMixin extends AnimalMixin implements FoxBridge {

    // @formatter:off
    @Invoker("addTrustedUUID") @Override public abstract void bridge$addTrustedUUID(UUID uuidIn);
    @Shadow abstract boolean isDefending();
    @Shadow abstract void setDefending(boolean defending);
    @Shadow abstract void setFaceplanted(boolean faceplanted);
    // @formatter:on

    @Override
    public boolean bridge$isDefending() {
        return this.isDefending();
    }

    @Override
    public void bridge$setDefending(boolean defending) {
        this.setDefending(defending);
    }

    @Override
    public void bridge$setFaceplanted(boolean faceplanted) {
        this.setFaceplanted(faceplanted);
    }

    @Inject(method = "pickUpItem", cancellable = true, at = @At("HEAD"))
    private void arclight$canMobPickup(ItemEntity itemEntity, CallbackInfo ci) {
        if (!((io.izzel.arclight.common.bridge.core.world.entity.item.ItemEntityBridge) itemEntity).bridge$canMobPickup()) {
            ci.cancel();
        }
    }

    @Redirect(method = "pickUpItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/animal/Fox;canHoldItem(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean arclight$pickupEvent(Fox foxEntity, ItemStack stack, ItemEntity itemEntity) {
        return CraftEventFactory.callEntityPickupItemEvent((Fox) (Object) this, itemEntity, stack.getCount() - 1, !this.canHoldItem(stack)).isCancelled();
    }

    @Inject(method = "pickUpItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/item/ItemEntity;discard()V"))
    private void arclight$pickCause(ItemEntity itemEntity, CallbackInfo ci) {
        itemEntity.bridge().bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PICKUP);
    }
}
