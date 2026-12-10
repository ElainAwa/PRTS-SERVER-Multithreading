/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.executor;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class MethodHandleEventExecutor implements org.bukkit.plugin.EventExecutor {

    public MethodHandleEventExecutor(java.lang.Class<? extends org.bukkit.event.Event> arg0, java.lang.invoke.MethodHandle arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public MethodHandleEventExecutor(java.lang.Class<? extends org.bukkit.event.Event> arg0, java.lang.reflect.Method arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void execute(org.bukkit.event.Listener arg0, org.bukkit.event.Event arg1) throws org.bukkit.event.EventException {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
