/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.command;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BufferedCommandSender implements org.bukkit.command.MessageCommandSender {

    public BufferedCommandSender() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void sendMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getBuffer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void reset() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
