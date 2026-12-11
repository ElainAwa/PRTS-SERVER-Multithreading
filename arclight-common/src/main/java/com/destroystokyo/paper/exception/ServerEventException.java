/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerEventException extends com.destroystokyo.paper.exception.ServerPluginException {

    public ServerEventException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.plugin.Plugin arg2, org.bukkit.event.Listener arg3, org.bukkit.event.Event arg4) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerEventException(java.lang.Throwable arg0, org.bukkit.plugin.Plugin arg1, org.bukkit.event.Listener arg2, org.bukkit.event.Event arg3) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerEventException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.plugin.Plugin arg4, org.bukkit.event.Listener arg5, org.bukkit.event.Event arg6) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.Listener getListener() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.Event getEvent() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
