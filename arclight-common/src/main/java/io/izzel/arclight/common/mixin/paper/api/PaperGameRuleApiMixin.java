/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.GameRule.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.GameRule.class, remap = false)
public abstract class PaperGameRuleApiMixin<T> {

    public java.lang.String translationKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
