package io.izzel.arclight.common.mixin.core.world.entity.animal;

import io.izzel.arclight.common.bridge.core.world.entity.LivingEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.BeeBridge;
import net.kyori.adventure.util.TriState;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Bee;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Bee.class)
public abstract class BeeMixin extends AnimalMixin implements BeeBridge {

    // @formatter:off
    @Shadow Bee.BeePollinateGoal beePollinateGoal;
    @Shadow private int numCropsGrownSincePollination;
    @Shadow int ticksWithoutNectarSinceExitingHive;
    @Shadow
    private boolean isRolling() {
        throw new AssertionError();
    }

    @Shadow
    private void setRolling(boolean rolling) {
        throw new AssertionError();
    }
    // @formatter:on

    @Unique
    private TriState arclight$rollingOverride = TriState.NOT_SET;

    @Override
    public int bridge$getCropsGrownSincePollination() {
        return this.numCropsGrownSincePollination;
    }

    @Override
    public void bridge$setCropsGrownSincePollination(int crops) {
        this.numCropsGrownSincePollination = crops;
    }

    @Override
    public int bridge$getTicksSincePollination() {
        return this.ticksWithoutNectarSinceExitingHive;
    }

    @Override
    public void bridge$setTicksSincePollination(int ticks) {
        this.ticksWithoutNectarSinceExitingHive = ticks;
    }

    @Override
    public boolean bridge$isRolling() {
        return this.isRolling();
    }

    @Override
    public void bridge$setRolling(boolean rolling) {
        this.setRolling(rolling);
    }

    @Override
    public TriState bridge$getRollingOverride() {
        return this.arclight$rollingOverride;
    }

    @Override
    public void bridge$setRollingOverride(TriState override) {
        this.arclight$rollingOverride = override;
    }

    @Inject(method = "isRolling", cancellable = true, at = @At("HEAD"))
    private void arclight$rollingOverride(CallbackInfoReturnable<Boolean> cir) {
        if (this.arclight$rollingOverride != TriState.NOT_SET) {
            cir.setReturnValue(this.arclight$rollingOverride.toBooleanOrElse(false));
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
    private void arclight$removePos(CompoundTag tag, CallbackInfo ci) {
        if (this.arclight$saveNotIncludeAll) {
            tag.remove("hive_pos");
            tag.remove("flower_pos");
        }
    }

    @Inject(method = "doHurtTarget", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"))
    private void arclight$sting(Entity entityIn, CallbackInfoReturnable<Boolean> cir) {
        ((LivingEntityBridge) entityIn).bridge$pushEffectCause(EntityPotionEffectEvent.Cause.ATTACK);
    }

    /**
     * @author IzzelAliz
     * @reason
     */
    @Overwrite
    public boolean hurt(DamageSource source, float amount) {
        if (this.isInvulnerableTo(source)) {
            return false;
        } else {
            boolean ret = super.hurt(source, amount);
            if (ret && !this.level().isClientSide) {
                this.beePollinateGoal.stopPollinating();
            }
            return ret;
        }
    }
}
