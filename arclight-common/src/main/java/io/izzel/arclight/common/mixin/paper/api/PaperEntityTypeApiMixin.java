/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.entity.EntityType.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.entity.EntityType.class, remap = false)
public abstract class PaperEntityTypeApiMixin {

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasDefaultAttributes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.attribute.Attributable getDefaultAttributes() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
