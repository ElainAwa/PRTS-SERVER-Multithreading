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
import org.spongepowered.asm.mixin.Shadow;

/** Defers MechanicalBearingBlockEntity assembly/disassembly transitions from parallel ModWaveScope
 * workers to end-of-wave host execution while letting steady-state rotation ticks run in parallel. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity", remap = false)
public abstract class PrtsCreateMechanicalBearingDeferMixin extends BlockEntity {

    @Shadow(remap = false)
    protected boolean assembleNextTick;

    protected PrtsCreateMechanicalBearingDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$deferAssemblyTickOnWorker(Operation<Void> original) {
        if (this.assembleNextTick && ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }

    @WrapMethod(method = "assemble()V", remap = false)
    private void prts$deferAssembleOnWorker(Operation<Void> original) {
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
    private void prts$deferDisassembleOnWorker(Operation<Void> original) {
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
