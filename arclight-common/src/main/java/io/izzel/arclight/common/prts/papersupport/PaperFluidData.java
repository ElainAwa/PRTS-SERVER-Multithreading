/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.papermc.paper.block.fluid.FluidData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.CraftFluid;
import org.bukkit.util.Vector;

public final class PaperFluidData implements FluidData {

    private final Level level;
    private final BlockPos pos;
    private final FluidState state;

    public PaperFluidData(Level level, BlockPos pos, FluidState state) {
        this.level = level;
        this.pos = pos;
        this.state = state;
    }

    @Override
    public org.bukkit.Fluid getFluidType() {
        return CraftFluid.minecraftToBukkit(this.state.getType());
    }

    @Override
    public FluidData clone() {
        return new PaperFluidData(this.level, this.pos, this.state);
    }

    @Override
    public Vector computeFlowDirection(Location location) {
        var flow = this.state.getFlow(this.level, this.pos);
        return new Vector(flow.x, flow.y, flow.z);
    }

    @Override
    public int getLevel() {
        return this.state.getAmount();
    }

    @Override
    public float computeHeight(Location location) {
        return this.state.getHeight(this.level, this.pos);
    }

    @Override
    public boolean isSource() {
        return this.state.isSource();
    }
}
