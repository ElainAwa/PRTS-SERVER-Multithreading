/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Stores the server tick count for the tick that is starting.
 */
public class ServerTickStartEvent extends org.bukkit.event.Event {

    private final int tickNumber;

    public ServerTickStartEvent(int tickNumber) {
        super();
        this.tickNumber = tickNumber;
    }

    public int getTickNumber() {
        return this.tickNumber;
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }
}
