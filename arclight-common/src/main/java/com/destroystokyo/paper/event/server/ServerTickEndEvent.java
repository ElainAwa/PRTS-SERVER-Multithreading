/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class ServerTickEndEvent extends org.bukkit.event.Event {

    public ServerTickEndEvent(int arg0, double arg1, long arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getTickNumber() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getTickDuration() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public long getTimeRemaining() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.event.HandlerList getHandlers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
