/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.effect;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

import java.util.function.BiConsumer;

public interface MobEffectBridge {

    default void bridge$forEachModifier(int amplifier, BiConsumer<Holder<Attribute>, AttributeModifier> consumer) {
        throw new AssertionError();
    }

    default boolean bridge$hasAttribute(Holder<Attribute> attribute) {
        throw new AssertionError();
    }
}
