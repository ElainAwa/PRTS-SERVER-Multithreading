/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperBooks;
import org.bukkit.inventory.meta.BookMeta;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaBook.class, remap = false)
public abstract class Paperinventory_CraftMetaBookMixin {

    private BookMeta self() {
        return (BookMeta) (Object) this;
    }

    public void addPages(net.kyori.adventure.text.Component[] arg0) {
        PaperBooks.unsignedAddPages(this.self(), arg0);
    }

    public net.kyori.adventure.text.Component author() {
        return null;
    }

    public org.bukkit.inventory.meta.BookMeta author(net.kyori.adventure.text.Component arg0) {
        return this.self();
    }

    public net.kyori.adventure.text.Component page(int arg0) {
        return PaperBooks.unsignedPage(this.self(), arg0);
    }

    public void page(int arg0, net.kyori.adventure.text.Component arg1) {
        PaperBooks.unsignedPage(this.self(), arg0, arg1);
    }

    public net.kyori.adventure.text.Component title() {
        return null;
    }

    public org.bukkit.inventory.meta.BookMeta title(net.kyori.adventure.text.Component arg0) {
        return this.self();
    }

    public org.bukkit.inventory.meta.BookMeta.BookMetaBuilder toBuilder() {
        return PaperBooks.unsignedBuilder();
    }
}
