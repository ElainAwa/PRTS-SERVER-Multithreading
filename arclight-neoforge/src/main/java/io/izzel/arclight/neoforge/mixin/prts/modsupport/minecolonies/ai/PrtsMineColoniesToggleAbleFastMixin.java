/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/** Eliminates per-collision BlockPos allocations in EntityAIInteractToggleAble and prunes
 * out-of-range and non-toggleable blocks before invoking expensive VoxelShape collision lookups. */
@LoadIfMod(modid = "minecolonies", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.ai.minimal.EntityAIInteractToggleAble", remap = false)
public abstract class PrtsMineColoniesToggleAbleFastMixin {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static final int PRTS_LENGTH_TO_CHECK = 2;
    @Unique
    private static final double PRTS_MIN_DISTANCE_SQR = 4.0D;

    @Unique
    private static volatile boolean prts$handleResolved;
    @Unique
    private static volatile MethodHandle prts$entityGetter;

    @Shadow(remap = false)
    private Map<BlockPos, Boolean> toggleAblePositions;

    @Final
    @Shadow(remap = false)
    private List<Object> toggleAbles;

    @Shadow(remap = false)
    private void resetAll() {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private int getHeightToCheck(Path path, int index) {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private boolean isValidBlockState(BlockState state) {
        throw new AssertionError();
    }

    @Unique
    private final BlockPos.MutableBlockPos prts$mutablePos = new BlockPos.MutableBlockPos();

    @Unique
    private boolean prts$onlyBuiltinToggleAbles;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$classifyToggleAbles(CallbackInfo ci) {
        boolean allBuiltin = true;
        if (this.toggleAbles != null) {
            for (int i = 0, n = this.toggleAbles.size(); i < n; i++) {
                Object entry = this.toggleAbles.get(i);
                if (entry == null) {
                    continue;
                }
                String name = entry.getClass().getName();
                if (!name.startsWith("com.minecolonies.core.entity.ai.minimal.EntityAIInteractToggleAble$")) {
                    allBuiltin = false;
                    break;
                }
            }
        }
        this.prts$onlyBuiltinToggleAbles = allBuiltin;
    }

    @WrapMethod(method = "checkPathBlocksCollided(Lnet/minecraft/world/level/pathfinder/Path;)V", remap = false)
    private void prts$checkPathBlocksCollidedFast(Path path, Operation<Void> original) {
        if (!KernelSettings.modParallelFast()) {
            original.call(path);
            return;
        }
        Entity mob = prts$getEntity();
        if (mob == null) {
            original.call(path);
            return;
        }
        if (path == null || path.isDone()) {
            this.resetAll();
            return;
        }
        Level level = mob.level();
        int nodeCount = path.getNodeCount();
        int maxLength = Math.min(path.getNextNodeIndex() + PRTS_LENGTH_TO_CHECK, nodeCount);
        for (int i = Math.max(0, path.getNextNodeIndex() - 2); i < maxLength; i++) {
            if (i == nodeCount - 1) {
                return;
            }
            Node current = path.getNode(i);
            Node next = path.getNode(i + 1);
            if (next.x == current.x && next.y == current.y && next.z == current.z) {
                continue;
            }
            Direction dir = (current.x == next.x && current.z == next.z)
                ? Direction.EAST
                : prts$directionFromXZDelta(next.x - current.x, next.z - current.z);
            int height = this.getHeightToCheck(path, i);
            for (int yOff = 0; yOff < height; yOff++) {
                prts$checkPosFast(mob, level, dir, current.x, current.y + yOff, current.z);
                prts$checkPosFast(mob, level, dir, next.x, next.y + yOff, next.z);
            }
        }
    }

    @Unique
    private void prts$checkPosFast(Entity mob, Level level, Direction dir, int x, int y, int z) {
        if (mob.distanceToSqr(x, mob.getY(), z) > PRTS_MIN_DISTANCE_SQR) {
            return;
        }
        BlockPos.MutableBlockPos mpos = this.prts$mutablePos.set(x, y, z);
        if (this.toggleAblePositions.containsKey(mpos)) {
            return;
        }
        BlockState state = level.getBlockState(mpos);
        if (state.isAir()) {
            return;
        }
        if (this.prts$onlyBuiltinToggleAbles) {
            Block block = state.getBlock();
            if (!(block instanceof DoorBlock || block instanceof FenceGateBlock || block instanceof TrapDoorBlock)) {
                return;
            }
        }
        if (!this.isValidBlockState(state)) {
            return;
        }
        VoxelShape shape = state.getCollisionShape(level, mpos);
        Direction.Axis axis = dir.getClockWise().getAxis();
        float width = mob.getBbWidth();
        if (shape.min(axis) + 0.1D < width && shape.max(axis) + 0.1D + width > 1.0D) {
            this.toggleAblePositions.put(mpos.immutable(), state.getValue(BlockStateProperties.OPEN));
        }
    }

    @Unique
    private static Direction prts$directionFromXZDelta(int dx, int dz) {
        if (dx == 0) {
            if (dz > 0) {
                return Direction.SOUTH;
            }
            if (dz < 0) {
                return Direction.NORTH;
            }
        } else if (dz == 0) {
            return dx > 0 ? Direction.EAST : Direction.WEST;
        }
        return Direction.NORTH;
    }

    @Unique
    private Entity prts$getEntity() {
        prts$ensureHandle(((Object) this).getClass());
        MethodHandle getter = prts$entityGetter;
        if (getter == null) {
            return null;
        }
        try {
            Object raw = getter.invoke((Object) this);
            return raw instanceof Entity e ? e : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Unique
    private static void prts$ensureHandle(Class<?> ownerClass) {
        if (prts$handleResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handleResolved) {
                return;
            }
            try {
                Field f = ownerClass.getDeclaredField("entity");
                f.setAccessible(true);
                prts$entityGetter = MethodHandles.lookup().unreflectGetter(f);
            } catch (Throwable ignored) {
                prts$entityGetter = null;
            } finally {
                prts$handleResolved = true;
            }
        }
    }
}
