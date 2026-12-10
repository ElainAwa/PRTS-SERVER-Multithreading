/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.configuration.ConfigurationSection.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.configuration.ConfigurationSection.class, remap = false)
public interface PaperConfigurationSectionApiMixin {

    public default net.kyori.adventure.text.Component getRichMessage(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component getRichMessage(
            java.lang.String arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setRichMessage(java.lang.String arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <C extends net.kyori.adventure.text.Component> C getComponent(
            java.lang.String arg0, net.kyori.adventure.text.serializer.ComponentDecoder<? super java.lang.String, C> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <C extends net.kyori.adventure.text.Component> C getComponent(
            java.lang.String arg0, net.kyori.adventure.text.serializer.ComponentDecoder<? super java.lang.String, C> arg1, C arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default <C extends net.kyori.adventure.text.Component> void setComponent(
            java.lang.String arg0, net.kyori.adventure.text.serializer.ComponentEncoder<C, java.lang.String> arg1, C arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
