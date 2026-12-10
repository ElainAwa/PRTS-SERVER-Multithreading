/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.attribute.AttributeInstance.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.attribute.AttributeInstance.class, remap = false)
public interface PaperAttributeInstanceApiMixin {

    public default org.bukkit.attribute.AttributeModifier getModifier(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removeModifier(net.kyori.adventure.key.Key arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.attribute.AttributeModifier getModifier(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void removeModifier(java.util.UUID arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addTransientModifier(org.bukkit.attribute.AttributeModifier arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
