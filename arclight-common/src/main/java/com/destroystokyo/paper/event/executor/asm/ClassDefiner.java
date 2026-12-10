/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.executor.asm;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface ClassDefiner {

    public default boolean isBypassAccessChecks() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Class<?> defineClass(java.lang.ClassLoader arg0, java.lang.String arg1, byte[] arg2);

    public static com.destroystokyo.paper.event.executor.asm.ClassDefiner getInstance() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
