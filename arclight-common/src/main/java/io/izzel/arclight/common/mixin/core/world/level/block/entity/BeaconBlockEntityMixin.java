package io.izzel.arclight.common.mixin.core.world.level.block.entity;

import io.izzel.arclight.common.bridge.core.world.level.block.entity.BeaconBlockEntityBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.bukkit.craftbukkit.v.potion.CraftPotionUtil;
import org.bukkit.potion.PotionEffect;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BeaconBlockEntity.class)
public abstract class BeaconBlockEntityMixin implements BeaconBlockEntityBridge {

    // @formatter:off
    @Shadow public int levels;
    @Shadow @Nullable public Holder<MobEffect> primaryPower;
    @Shadow @Nullable public Holder<MobEffect> secondaryPower;
    // @formatter:on

    @Unique
    private double arclight$effectRange = -1;

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    public void arclight$level(CompoundTag compoundTag, HolderLookup.Provider provider, CallbackInfo ci) {
        this.levels = compoundTag.getInt("Levels");
        this.arclight$effectRange = compoundTag.contains("Paper.Range") ? compoundTag.getDouble("Paper.Range") : -1;
    }

    @Inject(method = "saveAdditional", at = @At("RETURN"))
    private void arclight$saveRange(CompoundTag compoundTag, HolderLookup.Provider provider, CallbackInfo ci) {
        compoundTag.putDouble("Paper.Range", this.arclight$effectRange);
    }

    @Redirect(method = "applyEffects", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/phys/AABB;inflate(D)Lnet/minecraft/world/phys/AABB;"))
    private static AABB arclight$effectRange(
            AABB box,
            double range,
            Level level,
            BlockPos pos,
            int beaconLevel,
            Holder<MobEffect> primary,
            Holder<MobEffect> secondary
    ) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof BeaconBlockEntity) {
            range = ((BeaconBlockEntityBridge) entity).bridge$getEffectRange();
        }
        return box.inflate(range);
    }

    public PotionEffect getPrimaryEffect() {
        return (this.primaryPower != null) ? CraftPotionUtil.toBukkit(new MobEffectInstance(this.primaryPower, this.getLevel(), this.getAmplification(), true, true)) : null;
    }

    public PotionEffect getSecondaryEffect() {
        return (this.hasSecondaryEffect()) ? CraftPotionUtil.toBukkit(new MobEffectInstance(this.secondaryPower, getLevel(), getAmplification(), true, true)) : null;
    }

    private byte getAmplification() {
        byte b0 = 0;
        if (this.levels >= 4 && this.primaryPower == this.secondaryPower) {
            b0 = 1;
        }
        return b0;
    }

    private int getLevel() {
        int i = (9 + this.levels * 2) * 20;
        return i;
    }

    private boolean hasSecondaryEffect() {
        if (this.levels >= 4 && this.primaryPower != this.secondaryPower && this.secondaryPower != null) {
            return true;
        }
        return false;
    }

    @Override
    public PotionEffect bridge$getPrimaryEffect() {
        return getPrimaryEffect();
    }

    @Override
    public PotionEffect bridge$getSecondaryEffect() {
        return getSecondaryEffect();
    }

    @Override
    public double bridge$getEffectRange() {
        if (this.arclight$effectRange < 0) {
            return this.levels * 10 + 10;
        }
        return this.arclight$effectRange;
    }

    @Override
    public void bridge$setEffectRange(double range) {
        this.arclight$effectRange = range;
    }

    @Override
    public void bridge$resetEffectRange() {
        this.arclight$effectRange = -1;
    }
}
