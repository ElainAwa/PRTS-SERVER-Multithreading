/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.classloader;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ConfiguredPluginClassLoader extends java.io.Closeable {

    public io.papermc.paper.plugin.configuration.PluginMeta getConfiguration();

    public java.lang.Class<?> loadClass(java.lang.String arg0, boolean arg1, boolean arg2, boolean arg3) throws java.lang.ClassNotFoundException;

    public void init(org.bukkit.plugin.java.JavaPlugin arg0);

    public org.bukkit.plugin.java.JavaPlugin getPlugin();

    public io.papermc.paper.plugin.provider.classloader.PluginClassLoaderGroup getGroup();
}
