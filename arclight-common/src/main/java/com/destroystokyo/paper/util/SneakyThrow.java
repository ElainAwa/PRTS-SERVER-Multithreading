/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class SneakyThrow {

    public SneakyThrow() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void sneaky(java.lang.Throwable arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
