/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.sable;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.lang.reflect.Field;

/**
 * Preserves Sable's sable$blockSet field across recursive LevelChunk.setBlockState calls inside
 * SubLevel plot chunks so an inner block update cannot clear the outer frame's plot notification.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Mixin(value = LevelChunk.class, priority = 1500)
public abstract class PrtsSableLevelChunkGuardMixin {

    @Shadow
    @Final
    Level level;

    @Unique
    private static volatile Field prts$sableBlockSetField;

    @Unique
    private static volatile boolean prts$sableBlockSetResolved;

    @Unique
    private static Field prts$blockSetField() {
        if (!prts$sableBlockSetResolved) {
            try {
                Field f = LevelChunk.class.getDeclaredField("sable$blockSet");
                f.setAccessible(true);
                prts$sableBlockSetField = f;
            } catch (Throwable ignored) {
                prts$sableBlockSetField = null;
            }
            prts$sableBlockSetResolved = true;
        }
        return prts$sableBlockSetField;
    }

    @WrapMethod(method = "setBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;")
    private BlockState prts$preservePlotBlockSet(BlockPos pos, BlockState state, boolean isMoving,
                                                 Operation<BlockState> original) {
        if (this.level == null || pos == null
            || !PrtsSableBridge.isInSubLevelBounds(this.level, pos.getX() >> 4, pos.getZ() >> 4)) {
            return original.call(pos, state, isMoving);
        }
        Field f = prts$blockSetField();
        if (f == null) {
            return original.call(pos, state, isMoving);
        }
        Object prior = null;
        try {
            prior = f.get(this);
        } catch (Throwable ignored) {
            return original.call(pos, state, isMoving);
        }
        try {
            return original.call(pos, state, isMoving);
        } finally {
            if (prior != null) {
                try {
                    f.set(this, prior);
                } catch (Throwable ignored) {
                    // Best-effort restore of outer recursive frame's plot block marker.
                }
            }
        }
    }
}
