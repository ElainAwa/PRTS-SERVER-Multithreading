package io.izzel.arclight.common.mixin.core.world.entity.projectile;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.FireworkRocketEntityBridge;
import io.izzel.arclight.common.mixin.core.world.entity.EntityMixin;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin extends EntityMixin implements FireworkRocketEntityBridge {

    @Shadow
    @Final
    private static EntityDataAccessor<ItemStack> DATA_ID_FIREWORKS_ITEM;

    @Override
    public ItemStack bridge$getFireworkItem() {
        return ((FireworkRocketEntity) (Object) this).getEntityData().get(DATA_ID_FIREWORKS_ITEM);
    }

    @Override
    public void bridge$setFireworkItem(ItemStack item) {
        ((FireworkRocketEntity) (Object) this).getEntityData().set(DATA_ID_FIREWORKS_ITEM, item);
    }

    @Inject(method = "explode", cancellable = true, at = @At("HEAD"))
    private void arclight$fireworksExplode(CallbackInfo ci) {
        if (CraftEventFactory.callFireworkExplodeEvent((FireworkRocketEntity) (Object) this).isCancelled()) {
            ci.cancel();
        } else {
            this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.EXPLODE);
        }
    }
}
