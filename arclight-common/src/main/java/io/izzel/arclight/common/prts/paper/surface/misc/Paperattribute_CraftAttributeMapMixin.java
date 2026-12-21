/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.world.entity.ai.attributes.AttributeMapBridge;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import org.bukkit.craftbukkit.v.attribute.CraftAttribute;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.attribute.CraftAttributeMap.class, remap = false)
public abstract class Paperattribute_CraftAttributeMapMixin {

    @Shadow
    @Final
    private AttributeMap handle;

    public void registerAttribute(org.bukkit.attribute.Attribute attribute) {
        Preconditions.checkArgument(attribute != null, "attribute");
        ((AttributeMapBridge) this.handle).bridge$registerAttribute(CraftAttribute.bukkitToMinecraftHolder(attribute));
    }
}
