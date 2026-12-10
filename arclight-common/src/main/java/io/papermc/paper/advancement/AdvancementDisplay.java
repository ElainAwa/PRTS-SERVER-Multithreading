/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.advancement;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface AdvancementDisplay {

    public io.papermc.paper.advancement.AdvancementDisplay.Frame frame();

    public net.kyori.adventure.text.Component title();

    public net.kyori.adventure.text.Component description();

    public org.bukkit.inventory.ItemStack icon();

    public boolean doesShowToast();

    public boolean doesAnnounceToChat();

    public boolean isHidden();

    public org.bukkit.NamespacedKey backgroundPath();

    public net.kyori.adventure.text.Component displayName();

    public enum Frame implements net.kyori.adventure.translation.Translatable {
        CHALLENGE,
        GOAL,
        TASK;

        public static final net.kyori.adventure.util.Index<java.lang.String, io.papermc.paper.advancement.AdvancementDisplay.Frame> NAMES = null;

        public net.kyori.adventure.text.format.TextColor color() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String translationKey() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
