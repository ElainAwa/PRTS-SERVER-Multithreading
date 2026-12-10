/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.exception;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerException extends java.lang.Exception {

    public ServerException(java.lang.String arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerException(java.lang.String arg0, java.lang.Throwable arg1) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public ServerException(java.lang.Throwable arg0) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected ServerException(java.lang.String arg0, java.lang.Throwable arg1, boolean arg2, boolean arg3) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
