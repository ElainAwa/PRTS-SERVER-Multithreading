/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.surface.inventory;

import io.izzel.arclight.common.prts.papersupport.PaperBooks;
import net.minecraft.network.chat.Component;
import org.bukkit.inventory.meta.BookMeta;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.ArrayList;
import java.util.List;

@Mixin(value = org.bukkit.craftbukkit.v.inventory.CraftMetaBookSigned.class, remap = false)
public abstract class Paperinventory_CraftMetaBookSignedMixin {

    @Shadow
    protected List<Component> pages;

    private BookMeta self() {
        return (BookMeta) (Object) this;
    }

    public void addPages(net.kyori.adventure.text.Component[] arg0) {
        if (this.pages == null) {
            this.pages = new ArrayList<>();
        }
        PaperBooks.signedAddPages(this.pages, arg0);
    }

    public net.kyori.adventure.text.Component author() {
        return PaperBooks.signedAuthor(this.self());
    }

    public org.bukkit.inventory.meta.BookMeta author(net.kyori.adventure.text.Component arg0) {
        return PaperBooks.signedAuthor(this.self(), arg0);
    }

    public net.kyori.adventure.text.Component page(int arg0) {
        return PaperBooks.signedPage(this.pages, this.self(), arg0);
    }

    public void page(int arg0, net.kyori.adventure.text.Component arg1) {
        PaperBooks.signedPage(this.pages, this.self(), arg0, arg1);
    }

    public net.kyori.adventure.text.Component title() {
        return PaperBooks.signedTitle(this.self());
    }

    public org.bukkit.inventory.meta.BookMeta title(net.kyori.adventure.text.Component arg0) {
        return PaperBooks.signedTitle(this.self(), arg0);
    }

    public org.bukkit.inventory.meta.BookMeta.BookMetaBuilder toBuilder() {
        return PaperBooks.signedBuilder();
    }
}
