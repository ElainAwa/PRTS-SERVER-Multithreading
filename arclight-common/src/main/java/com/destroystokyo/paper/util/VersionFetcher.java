/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.util;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface VersionFetcher {

    public long getCacheTime();

    public net.kyori.adventure.text.Component getVersionMessage(java.lang.String arg0);

    public static class DummyVersionFetcher implements com.destroystokyo.paper.util.VersionFetcher {

        public DummyVersionFetcher() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public long getCacheTime() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public net.kyori.adventure.text.Component getVersionMessage(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
