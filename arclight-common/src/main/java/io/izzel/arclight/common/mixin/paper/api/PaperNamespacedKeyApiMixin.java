/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.NamespacedKey.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.NamespacedKey.class, remap = false)
public abstract class PaperNamespacedKeyApiMixin {

    public java.lang.String namespace() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String value() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String asString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
