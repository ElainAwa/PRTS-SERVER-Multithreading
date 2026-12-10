/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BlockDestroyEvent extends org.bukkit.event.block.BlockExpEvent implements org.bukkit.event.Cancellable {

    public BlockDestroyEvent(org.bukkit.block.Block arg0, org.bukkit.block.data.BlockData arg1, org.bukkit.block.data.BlockData arg2, int arg3, boolean arg4) {
        super((org.bukkit.block.Block) null, 0);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.data.BlockData getEffectBlock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setEffectBlock(org.bukkit.block.data.BlockData arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.block.data.BlockData getNewState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean willDrop() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setWillDrop(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean playEffect() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setPlayEffect(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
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
