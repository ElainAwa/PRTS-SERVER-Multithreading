/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface;

import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.attribute.CraftAttributeInstance.class, remap = false)
public abstract class Paperattribute_CraftAttributeInstanceMixin {

    public void addTransientModifier(org.bukkit.attribute.AttributeModifier arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.attribute.AttributeModifier getModifier(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.attribute.AttributeModifier getModifier(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void removeModifier(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void removeModifier(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
