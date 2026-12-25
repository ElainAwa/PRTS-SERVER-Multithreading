/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.minecolonies.ai;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.apache.logging.log4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Prevents ColonyPathingEdition's AbstractPathJob town-hall lookup from force-loading unloaded
 * town-hall chunks or spamming repetitive console warnings on every pathfinding job. */
@LoadIfMod(modid = "colonypathingedition", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.minecolonies.core.entity.pathfinding.pathjobs.AbstractPathJob",
    priority = 1500, remap = false)
public abstract class PrtsColonyPathingTownHallGuardMixin {

    @WrapOperation(
        method = "computeInitialValue()Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
        require = 0,
        expect = 1,
        remap = false)
    private BlockEntity prts$avoidUnloadedTownHallLookup(Level level, BlockPos pos,
                                                         Operation<BlockEntity> original) {
        if (level instanceof ServerLevel serverLevel
            && serverLevel.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return null;
        }
        return original.call(level, pos);
    }

    @WrapOperation(
        method = "computeInitialValue()Lnet/minecraft/world/level/block/entity/BlockEntity;",
        at = @At(value = "INVOKE",
            target = "Lorg/apache/logging/log4j/Logger;warn(Ljava/lang/String;)V"),
        require = 0,
        expect = 1,
        remap = false)
    private void prts$quietTownHallInvalidSpam(Logger logger, String message,
                                               Operation<Void> original) {
        if ("Town hall invalid!".equals(message)) {
            logger.debug(message);
            return;
        }
        original.call(logger, message);
    }
}
