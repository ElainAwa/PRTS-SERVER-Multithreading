/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class SlimeChangeDirectionEvent extends com.destroystokyo.paper.event.entity.SlimePathfindEvent {

    public SlimeChangeDirectionEvent(org.bukkit.entity.Slime arg0, float arg1) {
        super((org.bukkit.entity.Slime) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public float getNewYaw() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNewYaw(float arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
