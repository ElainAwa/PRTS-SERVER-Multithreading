/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.configuration;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PluginMeta {

    public java.lang.String getName();

    public default java.lang.String getDisplayName() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getMainClass();

    public org.bukkit.plugin.PluginLoadOrder getLoadOrder();

    public java.lang.String getVersion();

    public java.lang.String getLoggerPrefix();

    public java.util.List<java.lang.String> getPluginDependencies();

    public java.util.List<java.lang.String> getPluginSoftDependencies();

    public java.util.List<java.lang.String> getLoadBeforePlugins();

    public java.util.List<java.lang.String> getProvidedPlugins();

    public java.util.List<java.lang.String> getAuthors();

    public java.util.List<java.lang.String> getContributors();

    public java.lang.String getDescription();

    public java.lang.String getWebsite();

    public java.util.List<org.bukkit.permissions.Permission> getPermissions();

    public org.bukkit.permissions.PermissionDefault getPermissionDefault();

    public java.lang.String getAPIVersion();
}
