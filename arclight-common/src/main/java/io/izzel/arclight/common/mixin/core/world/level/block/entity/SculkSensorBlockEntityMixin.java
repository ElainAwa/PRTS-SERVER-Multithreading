/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.level.block.entity;

import io.izzel.arclight.common.bridge.core.world.level.block.entity.SculkSensorBlockEntityBridge;
import io.izzel.arclight.common.prts.papersupport.PaperBlockHelpers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.CalibratedSculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SculkSensorBlockEntity.class)
public abstract class SculkSensorBlockEntityMixin implements SculkSensorBlockEntityBridge {

    @Unique
    private Integer arclight$rangeOverride;

    @Override
    public Integer bridge$getRangeOverride() {
        return this.arclight$rangeOverride;
    }

    @Override
    public void bridge$setRangeOverride(int range) {
        this.arclight$rangeOverride = range;
    }

    @Inject(
        method = "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("RETURN")
    )
    private void arclight$bindUser(BlockPos pos, BlockState state, CallbackInfo ci) {
        PaperBlockHelpers.SculkSensors.bind((SculkSensorBlockEntity) (Object) this);
    }

    @Inject(
        method = "<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
        at = @At("RETURN")
    )
    private void arclight$bindTypedUser(BlockEntityType<?> type, BlockPos pos, BlockState state, CallbackInfo ci) {
        PaperBlockHelpers.SculkSensors.bind((SculkSensorBlockEntity) (Object) this);
    }

    @Inject(method = "saveAdditional", at = @At("RETURN"))
    private void arclight$writeRange(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        int defaultRange = ((Object) this) instanceof CalibratedSculkSensorBlockEntity ? 16 : 8;
        if (this.arclight$rangeOverride != null && this.arclight$rangeOverride != defaultRange) {
            tag.putInt("Paper.ListenerRange", this.arclight$rangeOverride);
        }
    }

    @Inject(method = "loadAdditional", at = @At("RETURN"))
    private void arclight$readRange(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (tag.contains("Paper.ListenerRange")) {
            this.arclight$rangeOverride = tag.getInt("Paper.ListenerRange");
        } else {
            this.arclight$rangeOverride = null;
        }
    }
}
