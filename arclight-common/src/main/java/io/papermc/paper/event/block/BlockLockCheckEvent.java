/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.block;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class BlockLockCheckEvent extends org.bukkit.event.block.BlockEvent {

    public BlockLockCheckEvent(org.bukkit.block.Block arg0, org.bukkit.entity.Player arg1, net.kyori.adventure.text.Component arg2, net.kyori.adventure.sound.Sound arg3) {
        super((org.bukkit.block.Block) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.block.LockableTileState getBlockState() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getPlayer() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getKeyItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setKeyItem(org.bukkit.inventory.ItemStack arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void resetKeyItem() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isUsingCustomKeyItemStack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.Event.Result getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setResult(org.bukkit.event.Event.Result arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void denyWithMessageAndSound(net.kyori.adventure.text.Component arg0, net.kyori.adventure.sound.Sound arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.text.Component getLockedMessage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLockedMessage(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.sound.Sound getLockedSound() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setLockedSound(net.kyori.adventure.sound.Sound arg0) {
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
