/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface RangedEntity extends org.bukkit.entity.Mob {

    public void rangedAttack(org.bukkit.entity.LivingEntity arg0, float arg1);

    public void setChargingAttack(boolean arg0);

    public default boolean isChargingAttack() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
