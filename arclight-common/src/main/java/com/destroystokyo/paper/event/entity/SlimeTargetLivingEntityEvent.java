/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class SlimeTargetLivingEntityEvent extends com.destroystokyo.paper.event.entity.SlimePathfindEvent {

    public SlimeTargetLivingEntityEvent(org.bukkit.entity.Slime arg0, org.bukkit.entity.LivingEntity arg1) {
        super((org.bukkit.entity.Slime) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getTarget() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
