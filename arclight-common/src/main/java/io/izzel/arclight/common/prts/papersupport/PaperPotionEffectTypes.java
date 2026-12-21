/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.effect.MobEffectBridge;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.craftbukkit.v.attribute.CraftAttribute;
import org.bukkit.craftbukkit.v.attribute.CraftAttributeInstance;
import org.bukkit.craftbukkit.v.potion.CraftPotionEffectType;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;

public final class PaperPotionEffectTypes {

    private PaperPotionEffectTypes() {
    }

    public static Map<Attribute, AttributeModifier> getEffectAttributes(PotionEffectType type) {
        MobEffect handle = handle(type);
        Map<Attribute, AttributeModifier> attributes = new HashMap<>();
        ((MobEffectBridge) handle).bridge$forEachModifier(0, (attribute, modifier) -> attributes.put(
            CraftAttribute.minecraftHolderToBukkit(attribute),
            CraftAttributeInstance.convert(modifier)
        ));
        return Map.copyOf(attributes);
    }

    public static double getAttributeModifierAmount(PotionEffectType type, Attribute attribute, int effectAmplifier) {
        Preconditions.checkArgument(effectAmplifier >= 0, "effectAmplifier must be greater than or equal to 0");
        Holder<net.minecraft.world.entity.ai.attributes.Attribute> nmsAttribute =
            CraftAttribute.bukkitToMinecraftHolder(attribute);
        MobEffect handle = handle(type);
        Preconditions.checkArgument(
            ((MobEffectBridge) handle).bridge$hasAttribute(nmsAttribute),
            attribute + " is not present on " + type.getKey()
        );
        double[] amount = new double[1];
        ((MobEffectBridge) handle).bridge$forEachModifier(effectAmplifier, (holder, modifier) -> {
            if (holder.equals(nmsAttribute)) {
                amount[0] = modifier.amount();
            }
        });
        return amount[0];
    }

    public static PotionEffectType.Category getEffectCategory(PotionEffectType type) {
        MobEffectCategory category = handle(type).getCategory();
        return switch (category) {
            case BENEFICIAL -> PotionEffectType.Category.BENEFICIAL;
            case HARMFUL -> PotionEffectType.Category.HARMFUL;
            case NEUTRAL -> PotionEffectType.Category.NEUTRAL;
        };
    }

    private static MobEffect handle(PotionEffectType type) {
        return ((CraftPotionEffectType) type).getHandle();
    }
}
