/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.network;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface StatusClient extends com.destroystokyo.paper.network.NetworkClient {

    public default boolean isLegacy() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
