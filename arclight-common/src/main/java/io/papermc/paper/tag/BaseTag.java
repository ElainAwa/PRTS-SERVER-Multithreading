/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.tag;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public abstract class BaseTag<T extends org.bukkit.Keyed, C extends io.papermc.paper.tag.BaseTag<T, C>> implements org.bukkit.Tag<T> {
    protected final org.bukkit.NamespacedKey key = null;
    protected final java.util.Set<T> tagged = null;

    public BaseTag(java.lang.Class<T> arg0, org.bukkit.NamespacedKey arg1, java.util.function.Predicate<T> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public BaseTag(java.lang.Class<T> arg0, org.bukkit.NamespacedKey arg1, T... arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public BaseTag(java.lang.Class<T> arg0, org.bukkit.NamespacedKey arg1, java.util.Collection<T> arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public BaseTag(java.lang.Class<T> arg0, org.bukkit.NamespacedKey arg1, java.util.Collection<T> arg2, java.util.function.Predicate<T>... arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C lock() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isLocked() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Set<T> getValues() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isTagged(T arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C add(org.bukkit.Tag<T>... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C add(T... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C add(java.util.Collection<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C add(java.util.function.Predicate<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C contains(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C endsWith(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C startsWith(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C not(org.bukkit.Tag<T>... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C not(T... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C not(java.util.Collection<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C not(java.util.function.Predicate<T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C notContains(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C notEndsWith(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C notStartsWith(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public C ensureSize(java.lang.String arg0, int arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected abstract java.util.Set<T> getAllPossibleValues();

    protected abstract java.lang.String getName(T arg0);
}
