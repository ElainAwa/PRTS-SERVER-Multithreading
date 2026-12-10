/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.bootstrap;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface PluginProviderContext {

    public io.papermc.paper.plugin.configuration.PluginMeta getConfiguration();

    public java.nio.file.Path getDataDirectory();

    public net.kyori.adventure.text.logger.slf4j.ComponentLogger getLogger();

    public java.nio.file.Path getPluginSource();
}
