/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.player;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PlayerClientOptionsChangeEvent extends org.bukkit.event.player.PlayerEvent {

    public PlayerClientOptionsChangeEvent(org.bukkit.entity.Player arg0, java.lang.String arg1, int arg2, com.destroystokyo.paper.ClientOption.ChatVisibility arg3, boolean arg4, com.destroystokyo.paper.SkinParts arg5, org.bukkit.inventory.MainHand arg6) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public PlayerClientOptionsChangeEvent(org.bukkit.entity.Player arg0, java.util.Map<com.destroystokyo.paper.ClientOption<?>, ?> arg1) {
        super((org.bukkit.entity.Player) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getLocale() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasLocaleChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getViewDistance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasViewDistanceChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.ClientOption.ChatVisibility getChatVisibility() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChatVisibilityChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChatColorsEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasChatColorsEnabledChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.SkinParts getSkinParts() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasSkinPartsChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.MainHand getMainHand() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasMainHandChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean allowsServerListings() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasAllowServerListingsChanged() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasTextFilteringEnabled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean hasTextFilteringChanged() {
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
