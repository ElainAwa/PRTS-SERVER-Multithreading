/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.trim.TrimMaterial.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.trim.TrimMaterial.class, remap = false)
public interface PaperTrimMaterialApiMixin {

    public default net.kyori.adventure.text.Component description() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String getTranslationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
