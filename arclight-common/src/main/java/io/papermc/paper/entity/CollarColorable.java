/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface CollarColorable extends org.bukkit.entity.LivingEntity {

    public org.bukkit.DyeColor getCollarColor();

    public void setCollarColor(org.bukkit.DyeColor arg0);
}
