/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity.ai;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class GoalKey<T extends org.bukkit.entity.Mob> {

    private GoalKey(java.lang.Class<T> arg0, org.bukkit.NamespacedKey arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.Class<T> getEntityClass() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.NamespacedKey getNamespacedKey() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean equals(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int hashCode() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String toString() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public static <A extends org.bukkit.entity.Mob> com.destroystokyo.paper.entity.ai.GoalKey<A> of(java.lang.Class<A> arg0, org.bukkit.NamespacedKey arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
