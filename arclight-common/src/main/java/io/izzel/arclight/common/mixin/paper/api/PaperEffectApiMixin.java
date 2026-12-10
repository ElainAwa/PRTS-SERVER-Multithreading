/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.Effect.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.Effect.class, remap = false)
public abstract class PaperEffectApiMixin {

    public boolean isApplicable(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
