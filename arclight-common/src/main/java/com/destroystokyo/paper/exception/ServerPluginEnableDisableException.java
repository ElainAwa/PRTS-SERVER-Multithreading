/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerPluginEnableDisableException extends com.destroystokyo.paper.exception.ServerPluginException {

    public ServerPluginEnableDisableException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.plugin.Plugin arg2) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerPluginEnableDisableException(java.lang.Throwable arg0, org.bukkit.plugin.Plugin arg1) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerPluginEnableDisableException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.plugin.Plugin arg4) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
