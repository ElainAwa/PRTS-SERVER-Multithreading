/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerPluginMessageException extends com.destroystokyo.paper.exception.ServerPluginException {

    public ServerPluginMessageException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.plugin.Plugin arg2, org.bukkit.entity.Player arg3, java.lang.String arg4, byte[] arg5) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerPluginMessageException(java.lang.Throwable arg0, org.bukkit.plugin.Plugin arg1, org.bukkit.entity.Player arg2, java.lang.String arg3, byte[] arg4) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerPluginMessageException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.plugin.Plugin arg4, org.bukkit.entity.Player arg5, java.lang.String arg6, byte[] arg7) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getChannel() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public byte[] getData() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
