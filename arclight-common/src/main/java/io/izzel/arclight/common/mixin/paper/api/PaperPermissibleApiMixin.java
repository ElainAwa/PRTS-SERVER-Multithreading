/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.permissions.Permissible.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.permissions.Permissible.class, remap = false)
public interface PaperPermissibleApiMixin {

    public default net.kyori.adventure.util.TriState permissionValue(org.bukkit.permissions.Permission arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.util.TriState permissionValue(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
