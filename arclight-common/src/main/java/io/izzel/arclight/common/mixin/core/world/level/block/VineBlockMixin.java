package io.izzel.arclight.common.mixin.core.world.level.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VineBlock.class)
public abstract class VineBlockMixin extends BlockMixin {

    // Wrap ServerLevel.setBlock instead of @Overwrite so mod mixins wrapping vine spread callsites
    // (such as sub-level plot boundary guards) compose cleanly alongside Bukkit grow/spread events.
    @WrapOperation(
        method = "randomTick",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"
        )
    )
    private boolean arclight$vineSpreadEvent(ServerLevel level, BlockPos targetPos, BlockState newState, int flags,
                                             Operation<Boolean> original, @Local(argsOnly = true) BlockPos sourcePos) {
        if (targetPos.equals(sourcePos)) {
            return CraftEventFactory.handleBlockGrowEvent(level, targetPos, newState, flags);
        }
        return CraftEventFactory.handleBlockSpreadEvent(level, sourcePos, targetPos, newState, flags);
    }
}
