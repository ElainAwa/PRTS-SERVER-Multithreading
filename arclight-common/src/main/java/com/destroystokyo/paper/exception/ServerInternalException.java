/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerInternalException extends com.destroystokyo.paper.exception.ServerException {

    public ServerInternalException(java.lang.String arg0) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerInternalException(java.lang.String arg0, java.lang.Throwable arg1) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerInternalException(java.lang.Throwable arg0) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerInternalException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3) {
        super((java.lang.String) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static void reportInternalException(java.lang.Throwable arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
