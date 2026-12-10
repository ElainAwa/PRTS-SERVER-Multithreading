/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.block.fluid.type;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface FallingFluidData extends io.papermc.paper.block.fluid.FluidData {

    public boolean isFalling();
}
