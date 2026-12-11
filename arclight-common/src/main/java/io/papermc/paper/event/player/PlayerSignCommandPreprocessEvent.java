/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerSignCommandPreprocessEvent extends org.bukkit.event.player.PlayerCommandPreprocessEvent {

    public PlayerSignCommandPreprocessEvent(org.bukkit.entity.Player arg0, java.lang.String arg1, java.util.Set<org.bukkit.entity.Player> arg2, org.bukkit.block.Sign arg3, org.bukkit.block.sign.Side arg4) {
        super((org.bukkit.entity.Player) null, (java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.Sign getSign() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.sign.Side getSide() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
