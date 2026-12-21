/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.PhantomBridge;
import io.izzel.arclight.common.mixin.core.world.entity.MobMixin;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.monster.Phantom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(Phantom.class)
public abstract class PhantomMixin extends MobMixin implements PhantomBridge {

    @Shadow
    BlockPos anchorPoint;

    @Unique
    private boolean arclight$shouldBurnInDay = true;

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

    @Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
    private void arclight$writeSpawningEntity(CompoundTag compound, CallbackInfo ci) {
        if (this.arclight$spawningEntity != null) {
            compound.putUUID("Paper.SpawningEntity", this.arclight$spawningEntity);
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
    private void arclight$readSpawningEntity(CompoundTag compound, CallbackInfo ci) {
        if (compound.hasUUID("Paper.SpawningEntity")) {
            this.arclight$spawningEntity = compound.getUUID("Paper.SpawningEntity");
        }
    }

    @Override
    public boolean bridge$shouldBurnInDay() {
        return this.arclight$shouldBurnInDay;
    }

    @Override
    public void bridge$setShouldBurnInDay(boolean shouldBurnInDay) {
        this.arclight$shouldBurnInDay = shouldBurnInDay;
    }

    @Override
    public BlockPos bridge$getAnchorPoint() {
        return this.anchorPoint;
    }

    @Override
    public void bridge$setAnchorPoint(BlockPos anchorPoint) {
        this.anchorPoint = anchorPoint;
    }

    @Redirect(method = "aiStep", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/monster/Phantom;isSunBurnTick()Z"))
    private boolean arclight$shouldBurnInDay(Phantom phantom) {
        return this.arclight$shouldBurnInDay && this.isSunBurnTick();
    }
}
