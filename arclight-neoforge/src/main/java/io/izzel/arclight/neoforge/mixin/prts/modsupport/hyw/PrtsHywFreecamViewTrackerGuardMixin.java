/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.hyw;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/** Upgrades FreecamViewTracker.STATES and defers off-thread block-state syncs to the host thread. */
@LoadIfMod(modid = "hundred_years_war", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "ydmsama.hundred_years_war.main.utils.FreecamViewTracker", remap = false)
public abstract class PrtsHywFreecamViewTrackerGuardMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<UUID, Object> STATES;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$upgradeFreecamStates(CallbackInfo ci) {
        STATES = PrtsModConcurrency.newNullSafeConcurrentMap(STATES);
    }

    @WrapMethod(
        method = "onBlockStateChange(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        remap = false)
    private static void prts$deferOffThreadFreecamSync(
        ServerLevel level, BlockPos pos, BlockState newState, Operation<Void> original) {
        MinecraftServer server = level != null ? level.getServer() : null;
        if (server != null && !server.isSameThread()) {
            if (STATES == null || STATES.isEmpty() || pos == null) {
                return;
            }
            BlockPos imm = pos.immutable();
            Runnable task = () -> original.call(level, imm, newState);
            ModWaveScope scope = ModWaveScope.current();
            if (scope != null) {
                scope.deferWorldSyncAction(task);
            } else {
                server.execute(task);
            }
            return;
        }
        original.call(level, pos, newState);
    }
}
