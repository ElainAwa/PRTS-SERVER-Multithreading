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

/** Defers ChainGearshiftBlockEntity.analogSignalChanged atomically to host execution so detach,
 * signal update, and re-attach execute together without racing sibling kinetic islands. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.chainDrive.ChainGearshiftBlockEntity", remap = false)
public abstract class PrtsCreateChainGearshiftDeferMixin extends BlockEntity {

    protected PrtsCreateChainGearshiftDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapMethod(method = "analogSignalChanged(I)V", remap = false)
    private void prts$deferAnalogSignalChanged(int newSignal, Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide) {
                    original.call(newSignal);
                }
            });
            return;
        }
        original.call(newSignal);
    }
}
