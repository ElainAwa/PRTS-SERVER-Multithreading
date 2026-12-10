/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerTabCompleteException extends com.destroystokyo.paper.exception.ServerCommandException {

    public ServerTabCompleteException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.command.Command arg2, org.bukkit.command.CommandSender arg3, java.lang.String[] arg4) {
        super((java.lang.Throwable) null, (org.bukkit.command.Command) null, (org.bukkit.command.CommandSender) null, (java.lang.String[]) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerTabCompleteException(java.lang.Throwable arg0, org.bukkit.command.Command arg1, org.bukkit.command.CommandSender arg2, java.lang.String[] arg3) {
        super((java.lang.Throwable) null, (org.bukkit.command.Command) null, (org.bukkit.command.CommandSender) null, (java.lang.String[]) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerTabCompleteException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.command.Command arg4, org.bukkit.command.CommandSender arg5, java.lang.String[] arg6) {
        super((java.lang.Throwable) null, (org.bukkit.command.Command) null, (org.bukkit.command.CommandSender) null, (java.lang.String[]) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
