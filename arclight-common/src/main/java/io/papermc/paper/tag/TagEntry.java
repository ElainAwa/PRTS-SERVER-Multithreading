/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TagEntry<T> extends net.kyori.adventure.key.Keyed {

    public static <T> io.papermc.paper.tag.TagEntry<T> valueEntry(io.papermc.paper.registry.TypedKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> io.papermc.paper.tag.TagEntry<T> valueEntry(io.papermc.paper.registry.TypedKey<T> arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> io.papermc.paper.tag.TagEntry<T> tagEntry(io.papermc.paper.registry.tag.TagKey<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> io.papermc.paper.tag.TagEntry<T> tagEntry(io.papermc.paper.registry.tag.TagKey<T> arg0, boolean arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTag();

    public boolean isRequired();
}
