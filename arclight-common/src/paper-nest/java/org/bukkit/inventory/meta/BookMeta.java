/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.bukkit.inventory.meta;

import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;

import java.util.Collection;

/**
 * Nest host for the paper book builder. The host class is not shipped.
 */
public interface BookMeta extends Book {

    interface BookMetaBuilder extends Book.Builder {

        @Override
        BookMetaBuilder title(Component title);

        @Override
        BookMetaBuilder author(Component author);

        @Override
        BookMetaBuilder addPage(Component page);

        @Override
        BookMetaBuilder pages(Component... pages);

        @Override
        BookMetaBuilder pages(Collection<Component> pages);

        @Override
        BookMeta build();
    }
}
