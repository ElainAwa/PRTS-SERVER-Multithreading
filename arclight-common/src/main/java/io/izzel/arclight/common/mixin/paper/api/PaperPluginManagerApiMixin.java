/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.PluginManager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.PluginManager.class, remap = false)
public interface PaperPluginManagerApiMixin {

    public default boolean isTransitiveDependency(
            io.papermc.paper.plugin.configuration.PluginMeta arg0, io.papermc.paper.plugin.configuration.PluginMeta arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void overridePermissionManager(
            org.bukkit.plugin.Plugin arg0, io.papermc.paper.plugin.PermissionManager arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
