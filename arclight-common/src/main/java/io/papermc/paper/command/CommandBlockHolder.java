/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface CommandBlockHolder {

    public java.lang.String getCommand();

    public void setCommand(java.lang.String arg0);

    public net.kyori.adventure.text.Component lastOutput();

    public void lastOutput(net.kyori.adventure.text.Component arg0);

    public int getSuccessCount();

    public void setSuccessCount(int arg0);
}
