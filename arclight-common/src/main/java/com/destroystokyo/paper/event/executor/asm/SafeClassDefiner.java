/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.executor.asm;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class SafeClassDefiner implements com.destroystokyo.paper.event.executor.asm.ClassDefiner {
    static final com.destroystokyo.paper.event.executor.asm.SafeClassDefiner INSTANCE = null;

    private SafeClassDefiner() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Class<?> defineClass(java.lang.ClassLoader arg0, java.lang.String arg1, byte[] arg2) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static class GeneratedClassLoader extends java.lang.ClassLoader {

        protected GeneratedClassLoader(java.lang.ClassLoader arg0) {
            super();
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.Object getClassLoadingLock(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean hasClass(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
