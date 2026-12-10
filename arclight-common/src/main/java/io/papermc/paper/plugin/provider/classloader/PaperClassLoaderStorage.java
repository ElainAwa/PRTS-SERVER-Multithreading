/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.classloader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PaperClassLoaderStorage {

    public static io.papermc.paper.plugin.provider.classloader.PaperClassLoaderStorage instance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup registerSpigotGroup(org.bukkit.plugin.java.PluginClassLoader arg0);

    public io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup registerOpenGroup(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);

    public io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup registerAccessBackedGroup(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0, io.papermc.paper.plugin.provider.classloader.ClassLoaderAccess arg1);

    public void unregisterClassloader(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);

    public boolean registerUnsafePlugin(io.papermc.paper.plugin.provider.classloader.ConfiguredPluginClassLoader arg0);
}
