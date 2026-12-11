/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.utils;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PaperPluginLogger extends java.util.logging.Logger {

    public static java.util.logging.Logger getLogger(org.bukkit.plugin.PluginDescriptionFile arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.util.logging.Logger getLogger(io.papermc.paper.plugin.configuration.PluginMeta arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private PaperPluginLogger(io.papermc.paper.plugin.configuration.PluginMeta arg0) {
        super((java.lang.String) null, (java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setParent(java.util.logging.Logger arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
