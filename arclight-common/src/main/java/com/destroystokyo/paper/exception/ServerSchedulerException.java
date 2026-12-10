/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerSchedulerException extends com.destroystokyo.paper.exception.ServerPluginException {

    public ServerSchedulerException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.scheduler.BukkitTask arg2) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerSchedulerException(java.lang.Throwable arg0, org.bukkit.scheduler.BukkitTask arg1) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerSchedulerException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.scheduler.BukkitTask arg4) {
        super((java.lang.Throwable) null, (org.bukkit.plugin.Plugin) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.scheduler.BukkitTask getTask() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
