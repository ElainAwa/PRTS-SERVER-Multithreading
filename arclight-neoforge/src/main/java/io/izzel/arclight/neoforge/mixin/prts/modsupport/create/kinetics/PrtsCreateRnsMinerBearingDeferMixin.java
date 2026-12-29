/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Defers CreateRNS MinerBearingBlockEntity contraption assembly and disassembly transitions
 * from its L1_LANE worker to post-wave host execution while steady-state rotation and mining
 * ticks execute off the server thread. */
@LoadIfMod(modid = "create_rns", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.bmaster.createrns.content.deposit.mining.contraption.MinerBearingBlockEntity", remap = false)
public abstract class PrtsCreateRnsMinerBearingDeferMixin extends BlockEntity {

    protected PrtsCreateRnsMinerBearingDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapMethod(method = "assemble()V", remap = false)
    private void prts$deferMinerAssembleOnWorker(Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }

    @WrapMethod(method = "disassemble()V", remap = false)
    private void prts$deferMinerDisassembleOnWorker(Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }
}
