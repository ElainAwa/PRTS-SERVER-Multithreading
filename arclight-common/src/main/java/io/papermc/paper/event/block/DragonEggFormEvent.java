/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class DragonEggFormEvent extends org.bukkit.event.block.BlockFormEvent {

    public DragonEggFormEvent(org.bukkit.block.Block arg0, org.bukkit.block.BlockState arg1, org.bukkit.boss.DragonBattle arg2) {
        super((org.bukkit.block.Block) null, (org.bukkit.block.BlockState) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.boss.DragonBattle getDragonBattle() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }
}
