/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.event.command;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class UnknownCommandEvent extends org.bukkit.event.Event {

    public UnknownCommandEvent(org.bukkit.command.CommandSender arg0, java.lang.String arg1, net.kyori.adventure.text.Component arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.command.CommandSender getSender() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getCommandLine() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component message() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void message(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
