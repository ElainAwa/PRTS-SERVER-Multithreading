/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.plugin.java.PluginClassLoader.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.plugin.java.PluginClassLoader.class, remap = false)
public abstract class PaperPluginClassLoaderApiMixin {

    public java.lang.Class<?> loadClass(
            java.lang.String arg0, boolean arg1, boolean arg2, boolean arg3) throws java.lang.ClassNotFoundException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.configuration.PluginMeta getConfiguration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void init(org.bukkit.plugin.java.JavaPlugin arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.plugin.java.JavaPlugin getPlugin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup getGroup() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
