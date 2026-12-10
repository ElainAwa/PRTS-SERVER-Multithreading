/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Leashable extends org.bukkit.entity.Entity {

    public boolean isLeashed();

    public org.bukkit.entity.Entity getLeashHolder() throws java.lang.IllegalStateException;

    public boolean setLeashHolder(org.bukkit.entity.Entity arg0);
}
