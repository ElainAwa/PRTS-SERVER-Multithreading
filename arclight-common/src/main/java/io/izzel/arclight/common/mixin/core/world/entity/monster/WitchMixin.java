package io.izzel.arclight.common.mixin.core.world.entity.monster;

import io.izzel.arclight.common.bridge.core.world.entity.monster.WitchBridge;
import io.izzel.arclight.common.mixin.core.world.entity.raid.RaiderMixin;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.item.alchemy.PotionContents;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(Witch.class)
public abstract class WitchMixin extends RaiderMixin implements WitchBridge {

    @Shadow
    private int usingTime;

    @Shadow
    @Final
    private static ResourceLocation SPEED_MODIFIER_DRINKING_ID;

    @Shadow
    @Final
    private static AttributeModifier SPEED_MODIFIER_DRINKING;

    @Decorate(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/alchemy/PotionContents;forEachEffect(Ljava/util/function/Consumer;)V"))
    private void arclight$reason(PotionContents instance, Consumer<MobEffectInstance> consumer) throws Throwable {
        Consumer<MobEffectInstance> wrapped = effect -> {
            bridge$pushEffectCause(EntityPotionEffectEvent.Cause.ATTACK);
            consumer.accept(effect);
        };
        DecorationOps.callsite().invoke(instance, wrapped);
    }

    @Override
    public int bridge$getUsingTime() {
        return this.usingTime;
    }

    @Override
    public void bridge$setUsingTime(int usingTime) {
        this.usingTime = usingTime;
    }

    @Override
    public void bridge$applyDrinkModifiers() {
        AttributeInstance attribute = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (attribute == null) {
            return;
        }
        attribute.removeModifier(SPEED_MODIFIER_DRINKING_ID);
        attribute.addTransientModifier(SPEED_MODIFIER_DRINKING);
    }
}
