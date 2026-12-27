/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Defers rare kinetic topology attach, validation, and dirty-network sync calls from parallel
 * ModWaveScope workers to end-of-wave host execution without intercepting detachKinetics alone. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntity", remap = false)
public abstract class PrtsCreateKineticTopologyDeferMixin extends BlockEntity {

    @Shadow(remap = false)
    public boolean networkDirty;

    @Shadow(remap = false)
    public abstract boolean needsSpeedUpdate();

    @Shadow(remap = false)
    public abstract boolean hasNetwork();

    protected PrtsCreateKineticTopologyDeferMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;attachKinetics()V"),
        remap = false)
    private void prts$deferTickAttachKinetics(@Coerce Object self, Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide && this.needsSpeedUpdate()) {
                    original.call(self);
                }
            });
            return;
        }
        original.call(self);
    }

    @WrapMethod(method = "validateKinetics()V", remap = false)
    private void prts$deferValidateKinetics(Operation<Void> original) {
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

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/KineticNetwork;updateNetwork()V"),
        remap = false)
    private void prts$deferDirtyNetworkSync(@Coerce Object net, Operation<Void> original) {
        if (ModWaveScope.active() && this.level != null && !this.level.isClientSide) {
            ModWaveScope.deferWorldSyncOnActiveWorkerScope(() -> {
                if (!this.isRemoved() && this.level != null && !this.level.isClientSide && this.hasNetwork()) {
                    original.call(net);
                    this.networkDirty = false;
                }
            });
            return;
        }
        original.call(net);
    }
}
