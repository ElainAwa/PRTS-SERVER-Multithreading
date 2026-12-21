/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.google.common.base.Preconditions;
import io.papermc.paper.block.fluid.FluidData;
import io.papermc.paper.world.MoonPhase;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Biome;
import org.bukkit.craftbukkit.v.CraftRegionAccessor;
import org.bukkit.craftbukkit.v.block.CraftBiome;
import org.bukkit.craftbukkit.v.util.CraftNamespacedKey;
import org.bukkit.util.BoundingBox;

public final class PaperRegions {

    private PaperRegions() {
    }

    public static Biome computedBiome(CraftRegionAccessor accessor, int x, int y, int z) {
        return CraftBiome.minecraftHolderToBukkit(accessor.getHandle().getBiome(new BlockPos(x, y, z)));
    }

    public static FluidData fluidData(CraftRegionAccessor accessor, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        return new PaperFluidData(accessor.getHandle().getLevel(), pos, accessor.getHandle().getFluidState(pos));
    }

    public static NamespacedKey key(CraftRegionAccessor accessor) {
        ServerLevelAccessor handle = accessor.getHandle();
        return CraftNamespacedKey.fromMinecraft(handle.getLevel().dimension().location());
    }

    public static MoonPhase moonPhase(CraftRegionAccessor accessor) {
        return MoonPhase.getPhase(accessor.getHandle().getLevel().getDayTime() / 24000L);
    }

    public static boolean hasCollisions(CraftRegionAccessor accessor, BoundingBox box) {
        Preconditions.checkArgument(box != null, "boundingBox cannot be null");
        AABB aabb = new AABB(box.getMinX(), box.getMinY(), box.getMinZ(), box.getMaxX(), box.getMaxY(), box.getMaxZ());
        return !accessor.getHandle().noCollision(aabb);
    }

    public static boolean lineOfSight(CraftRegionAccessor accessor, Location from, Location to) {
        Preconditions.checkArgument(from != null, "from parameter in lineOfSightExists cannot be null");
        Preconditions.checkArgument(to != null, "to parameter in lineOfSightExists cannot be null");
        if (from.getWorld() != to.getWorld()) {
            return false;
        }
        Vec3 start = new Vec3(from.getX(), from.getY(), from.getZ());
        Vec3 end = new Vec3(to.getX(), to.getY(), to.getZ());
        if (end.distanceToSqr(start) > 128D * 128D) {
            return false;
        }
        return accessor.getHandle().clip(new ClipContext(
            start,
            end,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            net.minecraft.world.phys.shapes.CollisionContext.empty()
        )).getType() == HitResult.Type.MISS;
    }
}
