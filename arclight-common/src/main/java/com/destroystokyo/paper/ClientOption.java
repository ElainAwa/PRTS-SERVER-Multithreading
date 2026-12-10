/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class ClientOption<T> {
    public static final com.destroystokyo.paper.ClientOption<com.destroystokyo.paper.SkinParts> SKIN_PARTS = null;
    public static final com.destroystokyo.paper.ClientOption<java.lang.Boolean> CHAT_COLORS_ENABLED = null;
    public static final com.destroystokyo.paper.ClientOption<com.destroystokyo.paper.ClientOption.ChatVisibility> CHAT_VISIBILITY = null;
    public static final com.destroystokyo.paper.ClientOption<java.lang.String> LOCALE = null;
    public static final com.destroystokyo.paper.ClientOption<org.bukkit.inventory.MainHand> MAIN_HAND = null;
    public static final com.destroystokyo.paper.ClientOption<java.lang.Integer> VIEW_DISTANCE = null;
    public static final com.destroystokyo.paper.ClientOption<java.lang.Boolean> ALLOW_SERVER_LISTINGS = null;
    public static final com.destroystokyo.paper.ClientOption<java.lang.Boolean> TEXT_FILTERING_ENABLED = null;

    private ClientOption(java.lang.Class<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Class<T> getType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public enum ChatVisibility implements net.kyori.adventure.translation.Translatable {
        FULL,
        SYSTEM,
        HIDDEN,
        UNKNOWN;

        public static final net.kyori.adventure.util.Index<java.lang.String, com.destroystokyo.paper.ClientOption.ChatVisibility> NAMES = null;

        public java.lang.String translationKey() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
