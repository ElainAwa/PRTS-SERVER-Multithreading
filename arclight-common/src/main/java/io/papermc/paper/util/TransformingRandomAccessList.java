/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class TransformingRandomAccessList<F, T> extends java.util.AbstractList<T> implements java.util.RandomAccess {
    final java.util.List<F> fromList = null;
    final java.util.function.Function<? super F, ? extends T> toFunction = null;
    final java.util.function.Function<? super T, ? extends F> fromFunction = null;

    public TransformingRandomAccessList(java.util.List<F> arg0, java.util.function.Function<? super F, ? extends T> arg1, java.util.function.Function<? super T, ? extends F> arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void clear() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public T get(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Iterator<T> iterator() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.ListIterator<T> listIterator(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isEmpty() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean removeIf(java.util.function.Predicate<? super T> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public T remove(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int size() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public T set(int arg0, T arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void add(int arg0, T arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    static abstract class TransformedListIterator<F, T> implements java.util.ListIterator<T>, java.util.Iterator<T> {
        final java.util.Iterator<F> backingIterator = null;

        TransformedListIterator(java.util.ListIterator<F> arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        static <A> java.util.ListIterator<A> cast(java.util.Iterator<A> arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final boolean hasPrevious() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final T previous() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final int nextIndex() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final int previousIndex() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void set(T arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void add(T arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        abstract T transform(F arg0);

        abstract F transformBack(T arg0);

        public final boolean hasNext() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final T next() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final void remove() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
