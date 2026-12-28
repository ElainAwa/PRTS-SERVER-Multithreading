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

/** Defers WindmillBearingBlockEntity reassembly ticks atomically on parallel workers so superclass
 * disassembly and subclass queuedReassembly checks never split across worker and host threads. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.bearing.WindmillBearingBlockEntity", remap = false)
public abstract class PrtsCreateWindmillBearingDeferMixin extends BlockEntity {

    @Shadow(remap = false)
    protected boolean assembleNextTick;

    @Shadow(remap = false)
    protected boolean queuedReassembly;

    protected PrtsCreateWindmillBearingDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapMethod(method = "tick()V", remap = false)
    private void prts$deferWindmillReassemblyTick(Operation<Void> original) {
        if ((this.assembleNextTick || this.queuedReassembly)
                && ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call();
                }
            });
            return;
        }
        original.call();
    }

    @WrapMethod(method = "disassembleForMovement()V", remap = false)
    private void prts$deferDisassembleForMovement(Operation<Void> original) {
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
