/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.misc;

import io.izzel.arclight.common.prts.papersupport.PaperAttributes;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = org.bukkit.craftbukkit.v.attribute.CraftAttributeInstance.class, remap = false)
public abstract class Paperattribute_CraftAttributeInstanceMixin {

    @Shadow
    private AttributeInstance handle;

    public void addTransientModifier(org.bukkit.attribute.AttributeModifier arg0) {
        PaperAttributes.addTransientModifier(this.handle, arg0);
    }

    public org.bukkit.attribute.AttributeModifier getModifier(java.util.UUID arg0) {
        return PaperAttributes.getModifier(this.handle, arg0);
    }

    public org.bukkit.attribute.AttributeModifier getModifier(net.kyori.adventure.key.Key arg0) {
        return PaperAttributes.getModifier(this.handle, arg0);
    }

    public void removeModifier(java.util.UUID arg0) {
        PaperAttributes.removeModifier(this.handle, arg0);
    }

    public void removeModifier(net.kyori.adventure.key.Key arg0) {
        PaperAttributes.removeModifier(this.handle, arg0);
    }
}
