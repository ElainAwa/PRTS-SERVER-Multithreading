/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.meta.BookMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class PaperBooks {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private PaperBooks() {
    }

    public static Component unsignedPage(BookMeta meta, int page) {
        return LEGACY.deserialize(meta.getPage(page));
    }

    public static void unsignedPage(BookMeta meta, int page, Component data) {
        meta.setPage(page, LEGACY.serialize(data == null ? Component.empty() : data));
    }

    public static void unsignedAddPages(BookMeta meta, Component[] pages) {
        for (Component page : pages) {
            meta.addPage(LEGACY.serialize(page == null ? Component.empty() : page));
        }
    }

    public static Component signedTitle(BookMeta meta) {
        return meta.getTitle() == null ? null : LEGACY.deserialize(meta.getTitle());
    }

    public static BookMeta signedTitle(BookMeta meta, Component title) {
        meta.setTitle(title == null ? null : LEGACY.serialize(title));
        return meta;
    }

    public static Component signedAuthor(BookMeta meta) {
        return meta.getAuthor() == null ? null : LEGACY.deserialize(meta.getAuthor());
    }

    public static BookMeta signedAuthor(BookMeta meta, Component author) {
        meta.setAuthor(author == null ? null : LEGACY.serialize(author));
        return meta;
    }

    public static Component signedPage(List<net.minecraft.network.chat.Component> pages, BookMeta meta, int page) {
        Preconditions.checkArgument(
            page > 0 && page <= meta.getPageCount(),
            "Invalid page number (%s/%s)",
            page,
            meta.getPageCount()
        );
        return PaperAdventure.toAdventure(pages.get(page - 1));
    }

    public static void signedPage(
            List<net.minecraft.network.chat.Component> pages,
            BookMeta meta,
            int page,
            Component data
    ) {
        Preconditions.checkArgument(
            page > 0 && page <= meta.getPageCount(),
            "Invalid page number (%s/%s)",
            page,
            meta.getPageCount()
        );
        pages.set(
            page - 1,
            data == null ? net.minecraft.network.chat.Component.empty() : PaperAdventure.toVanilla(data)
        );
    }

    public static void signedAddPages(List<net.minecraft.network.chat.Component> pages, Component[] added) {
        for (Component page : added) {
            pages.add(page == null ? net.minecraft.network.chat.Component.empty() : PaperAdventure.toVanilla(page));
        }
    }

    public static BookMeta.BookMetaBuilder unsignedBuilder() {
        return new Builder(false);
    }

    public static BookMeta.BookMetaBuilder signedBuilder() {
        return new Builder(true);
    }

    private static final class Builder implements BookMeta.BookMetaBuilder {

        private final boolean signed;
        private Component title;
        private Component author;
        private final List<Component> pages = new ArrayList<>();

        private Builder(boolean signed) {
            this.signed = signed;
        }

        @Override
        public BookMeta.BookMetaBuilder title(Component title) {
            this.title = title;
            return this;
        }

        @Override
        public BookMeta.BookMetaBuilder author(Component author) {
            this.author = author;
            return this;
        }

        @Override
        public BookMeta.BookMetaBuilder addPage(Component page) {
            this.pages.add(page);
            return this;
        }

        @Override
        public BookMeta.BookMetaBuilder pages(Component... pages) {
            for (Component page : pages) {
                this.pages.add(page);
            }
            return this;
        }

        @Override
        public BookMeta.BookMetaBuilder pages(Collection<Component> pages) {
            this.pages.addAll(pages);
            return this;
        }

        @Override
        public BookMeta build() {
            Material material = this.signed ? Material.WRITTEN_BOOK : Material.WRITABLE_BOOK;
            BookMeta meta = (BookMeta) Bukkit.getItemFactory().getItemMeta(material);
            if (this.signed) {
                signedTitle(meta, this.title);
                signedAuthor(meta, this.author);
            }
            unsignedAddPages(meta, this.pages.toArray(Component[]::new));
            return meta;
        }
    }
}
