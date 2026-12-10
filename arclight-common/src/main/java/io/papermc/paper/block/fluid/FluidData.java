/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.block.fluid;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface FluidData extends java.lang.Cloneable {

    public org.bukkit.Fluid getFluidType();

    public io.papermc.paper.block.fluid.FluidData clone();

    public org.bukkit.util.Vector computeFlowDirection(org.bukkit.Location arg0);

    public int getLevel();

    public float computeHeight(org.bukkit.Location arg0);

    public boolean isSource();
}
