/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface TeleportFlag {

    public enum EntityState implements io.papermc.paper.entity.TeleportFlag {
        RETAIN_PASSENGERS,
        RETAIN_VEHICLE,
        RETAIN_OPEN_INVENTORY;

    }

    public enum Relative implements io.papermc.paper.entity.TeleportFlag {
        X,
        Y,
        Z,
        YAW,
        PITCH;

    }
}
