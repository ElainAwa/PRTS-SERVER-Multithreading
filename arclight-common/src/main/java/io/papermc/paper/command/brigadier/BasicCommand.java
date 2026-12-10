/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.command.brigadier;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface BasicCommand {

    public void execute(io.papermc.paper.command.brigadier.CommandSourceStack arg0, java.lang.String[] arg1);

    public default java.util.Collection<java.lang.String> suggest(io.papermc.paper.command.brigadier.CommandSourceStack arg0, java.lang.String[] arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean canUse(org.bukkit.command.CommandSender arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.lang.String permission() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
