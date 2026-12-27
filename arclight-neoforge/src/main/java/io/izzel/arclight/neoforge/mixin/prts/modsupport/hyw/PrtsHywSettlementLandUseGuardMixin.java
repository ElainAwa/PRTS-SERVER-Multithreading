/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Defers off-thread SettlementLandUse.onBlockChanged callbacks to the host thread in the same tick. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.settlement.worldgen.SettlementLandUse", remap = false)
public abstract class PrtsHywSettlementLandUseGuardMixin {

    @WrapMethod(
        method = "onBlockChanged(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;)V",
        remap = false)
    private static void prts$deferOffThreadBlockChanged(
        ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState, Operation<Void> original) {
        MinecraftServer server = level != null ? level.getServer() : null;
        if (server != null && !server.isSameThread() && pos != null) {
            BlockPos imm = pos.immutable();
            Runnable task = () -> original.call(level, imm, oldState, newState);
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                scope.deferWorldSyncAction(task);
            } else {
                server.execute(task);
            }
            return;
        }
        original.call(level, pos, oldState, newState);
    }
}
