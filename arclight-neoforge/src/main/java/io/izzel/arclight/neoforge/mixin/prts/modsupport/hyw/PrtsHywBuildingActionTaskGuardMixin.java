/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Defers off-thread BuildingActionTaskManager.handleBlockStateChange callbacks to the host thread. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.template.BuildingActionTaskManager", remap = false)
public abstract class PrtsHywBuildingActionTaskGuardMixin {

    @WrapMethod(
        method = "handleBlockStateChange(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V",
        remap = false)
    private void prts$deferOffThreadTaskBlockChange(
        ServerLevel level, BlockPos pos, Operation<Void> original) {
        MinecraftServer server = level != null ? level.getServer() : null;
        if (server != null && !server.isSameThread() && pos != null) {
            BlockPos imm = pos.immutable();
            Runnable task = () -> original.call(level, imm);
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                scope.deferWorldSyncAction(task);
            } else {
                server.execute(task);
            }
            return;
        }
        original.call(level, pos);
    }
}
