/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.RegisteredListener.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.RegisteredListener.class, remap = false)
public abstract class PaperRegisteredListenerApiMixin {

    public org.bukkit.plugin.EventExecutor getExecutor() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
