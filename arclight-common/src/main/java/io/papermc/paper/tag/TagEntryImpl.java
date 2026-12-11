/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
record TagEntryImpl<T>(net.kyori.adventure.key.Key key, boolean isTag, boolean isRequired) implements io.papermc.paper.tag.TagEntry<T> {

    public final java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public final boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public net.kyori.adventure.key.Key key() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTag() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isRequired() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
