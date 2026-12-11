/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.inventory.meta.BookMeta.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.inventory.meta.BookMeta.class, remap = false)
public interface PaperBookMetaApiMixin {

    public default java.lang.String getPage(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPage(int arg0, java.lang.String arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<java.lang.String> getPages() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPages(java.util.List<java.lang.String> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void setPages(java.lang.String... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addPage(java.lang.String... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component title() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.meta.BookMeta title(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component author() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.meta.BookMeta author(net.kyori.adventure.text.Component arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default net.kyori.adventure.text.Component page(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void page(int arg0, net.kyori.adventure.text.Component arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void addPages(net.kyori.adventure.text.Component... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default org.bukkit.inventory.meta.BookMeta.BookMetaBuilder toBuilder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
