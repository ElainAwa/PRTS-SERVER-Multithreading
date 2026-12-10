/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class SlimeWanderEvent extends com.destroystokyo.paper.event.entity.SlimePathfindEvent {

    public SlimeWanderEvent(org.bukkit.entity.Slime arg0) {
        super((org.bukkit.entity.Slime) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
