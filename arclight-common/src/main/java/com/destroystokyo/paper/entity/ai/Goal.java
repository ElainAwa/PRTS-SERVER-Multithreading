/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity.ai;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Goal<T extends org.bukkit.entity.Mob> {

    public boolean shouldActivate();

    public default boolean shouldStayActive() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void start() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void stop() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void tick() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.entity.ai.GoalKey<T> getKey();

    public java.util.EnumSet<com.destroystokyo.paper.entity.ai.GoalType> getTypes();
}
