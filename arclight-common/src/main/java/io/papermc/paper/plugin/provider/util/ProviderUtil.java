/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.plugin.provider.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class ProviderUtil {

    public ProviderUtil() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> T loadClass(java.lang.String arg0, java.lang.Class<T> arg1, java.lang.ClassLoader arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <T> T loadClass(java.lang.String arg0, java.lang.Class<T> arg1, java.lang.ClassLoader arg2, java.lang.Runnable arg3) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
