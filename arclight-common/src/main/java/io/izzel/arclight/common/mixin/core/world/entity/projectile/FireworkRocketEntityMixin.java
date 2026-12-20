package io.izzel.arclight.common.mixin.core.world.entity.projectile;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.FireworkRocketEntityBridge;
import io.izzel.arclight.common.mixin.core.world.entity.EntityMixin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(FireworkRocketEntity.class)
public abstract class FireworkRocketEntityMixin extends EntityMixin implements FireworkRocketEntityBridge {

    @Shadow
    @Final
    private static EntityDataAccessor<ItemStack> DATA_ID_FIREWORKS_ITEM;

    @Unique
    private UUID arclight$spawningEntity;

    @Override
    public UUID bridge$getSpawningEntity() {
        return this.arclight$spawningEntity;
    }

    @Override
    public void bridge$setSpawningEntity(UUID spawningEntity) {
        this.arclight$spawningEntity = spawningEntity;
    }

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;DDD"
            + "Lnet/minecraft/world/item/ItemStack;)V",
        at = @At("RETURN")
    )
    private void arclight$captureShot(
            Level level, Entity shooter, double x, double y, double z, ItemStack stack, CallbackInfo ci
    ) {
        this.arclight$captureShooter(shooter);
    }

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/entity/LivingEntity;)V",
        at = @At("RETURN")
    )
    private void arclight$captureBoost(Level level, ItemStack stack, LivingEntity shooter, CallbackInfo ci) {
        this.arclight$captureShooter(shooter);
    }

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/entity/Entity;DDDZ)V",
        at = @At("RETURN")
    )
    private void arclight$captureCrossbow(
            Level level,
            ItemStack stack,
            Entity shooter,
            double x,
            double y,
            double z,
            boolean shotAtAngle,
            CallbackInfo ci
    ) {
        this.arclight$captureShooter(shooter);
    }

    @Unique
    private void arclight$captureShooter(Entity shooter) {
        if (shooter != null) {
            this.arclight$spawningEntity = shooter.getUUID();
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
    private void arclight$writeSpawningEntity(CompoundTag compound, CallbackInfo ci) {
        if (this.arclight$spawningEntity != null) {
            compound.putUUID("SpawningEntity", this.arclight$spawningEntity);
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
    private void arclight$readSpawningEntity(CompoundTag compound, CallbackInfo ci) {
        if (compound.hasUUID("SpawningEntity")) {
            this.arclight$spawningEntity = compound.getUUID("SpawningEntity");
        }
    }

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
