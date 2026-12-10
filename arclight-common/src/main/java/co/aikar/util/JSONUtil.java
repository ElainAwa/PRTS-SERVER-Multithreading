/* SPDX-License-Identifier: GPL-3.0-or-later */
package co.aikar.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class JSONUtil {

    private JSONUtil() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.util.JSONUtil.JSONPair pair(java.lang.String arg0, java.lang.Object arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static co.aikar.util.JSONUtil.JSONPair pair(long arg0, java.lang.Object arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.util.Map<java.lang.String, java.lang.Object> createObject(co.aikar.util.JSONUtil.JSONPair... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.util.Map<java.lang.String, java.lang.Object> appendObjectData(java.util.Map arg0, co.aikar.util.JSONUtil.JSONPair... arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static java.util.List toArray(java.lang.Object... arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <E> java.util.List toArrayMapper(E[] arg0, com.google.common.base.Function<E, java.lang.Object> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <E> java.util.List toArrayMapper(java.lang.Iterable<E> arg0, com.google.common.base.Function<E, java.lang.Object> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <E> java.util.Map toObjectMapper(E[] arg0, com.google.common.base.Function<E, co.aikar.util.JSONUtil.JSONPair> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <E> java.util.Map toObjectMapper(java.lang.Iterable<E> arg0, com.google.common.base.Function<E, co.aikar.util.JSONUtil.JSONPair> arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static class JSONPair {
        final java.lang.String key = null;
        final java.lang.Object val = null;

        JSONPair(java.lang.String arg0, java.lang.Object arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
