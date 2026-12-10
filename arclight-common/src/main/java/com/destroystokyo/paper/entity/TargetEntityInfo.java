/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class TargetEntityInfo {

    public TargetEntityInfo(org.bukkit.entity.Entity arg0, org.bukkit.util.Vector arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Entity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.Vector getHitVector() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
