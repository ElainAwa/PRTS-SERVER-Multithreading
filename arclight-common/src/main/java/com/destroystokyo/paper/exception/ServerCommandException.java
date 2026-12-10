/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerCommandException extends com.destroystokyo.paper.exception.ServerException {

    public ServerCommandException(java.lang.String arg0, java.lang.Throwable arg1, org.bukkit.command.Command arg2, org.bukkit.command.CommandSender arg3, java.lang.String[] arg4) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerCommandException(java.lang.Throwable arg0, org.bukkit.command.Command arg1, org.bukkit.command.CommandSender arg2, java.lang.String[] arg3) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerCommandException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3, org.bukkit.command.Command arg4, org.bukkit.command.CommandSender arg5, java.lang.String[] arg6) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.Command getCommand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.CommandSender getCommandSender() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String[] getArguments() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
