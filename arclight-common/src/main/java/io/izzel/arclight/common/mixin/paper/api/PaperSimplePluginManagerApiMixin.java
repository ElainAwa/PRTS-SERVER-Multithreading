/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.SimplePluginManager.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.SimplePluginManager.class, remap = false)
public abstract class PaperSimplePluginManagerApiMixin {

    public org.bukkit.plugin.Plugin[] loadPlugins(java.io.File arg0, java.util.List<java.io.File> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void clearPermissions() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTransitiveDependency(
            io.papermc.paper.plugin.configuration.PluginMeta arg0, io.papermc.paper.plugin.configuration.PluginMeta arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void overridePermissionManager(
            org.bukkit.plugin.Plugin arg0, io.papermc.paper.plugin.PermissionManager arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void addPermissions(java.util.List<org.bukkit.permissions.Permission> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
