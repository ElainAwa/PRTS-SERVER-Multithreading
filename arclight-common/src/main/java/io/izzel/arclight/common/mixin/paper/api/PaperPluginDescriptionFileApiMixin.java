/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.PluginDescriptionFile.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.PluginDescriptionFile.class, remap = false)
public abstract class PaperPluginDescriptionFileApiMixin {

    public java.lang.String getPaperPluginLoader() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getMainClass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.plugin.PluginLoadOrder getLoadOrder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getLoggerPrefix() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getPluginDependencies() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getPluginSoftDependencies() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getLoadBeforePlugins() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<java.lang.String> getProvidedPlugins() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
