/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.effect;

import io.izzel.arclight.common.bridge.core.world.effect.MobEffectBridge;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Map;
import java.util.function.BiConsumer;

@Mixin(MobEffect.class)
public abstract class MobEffectMixin implements MobEffectBridge {

    @Shadow
    private Map<Holder<Attribute>, ?> attributeModifiers;

    @Shadow
    public abstract void createModifiers(int amplifier, BiConsumer<Holder<Attribute>, AttributeModifier> consumer);

    @Override
    public void bridge$forEachModifier(int amplifier, BiConsumer<Holder<Attribute>, AttributeModifier> consumer) {
        this.createModifiers(amplifier, consumer);
    }

    @Override
    public boolean bridge$hasAttribute(Holder<Attribute> attribute) {
        return this.attributeModifiers.containsKey(attribute);
    }
}
