/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.joml.Vector3d;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;

/** Isolates BoreheadBearingBlockEntity static scratch fields and clears stale mining state on NBT read. */
@LoadIfMod(modid = "offroad", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.ryanhcode.offroad.content.blocks.borehead_bearing.BoreheadBearingBlockEntity", remap = false)
public abstract class PrtsOffroadBoreheadScratchMixin {

    @Shadow(remap = false)
    @Final
    private ObjectArrayList<Vector3d> centerMiningPositions;

    @Shadow(remap = false)
    @Final
    private Set<BlockPos> visitedPositions;

    @Unique
    private static final Object PRTS_MINING_LOCK = new Object();

    @Unique
    private static final ThreadLocal<BlockPos.MutableBlockPos> PRTS_CURSOR =
        ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

    @Unique
    private static final ThreadLocal<Vector3d> PRTS_POS = ThreadLocal.withInitial(Vector3d::new);

    @Inject(method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("HEAD"), remap = false)
    private void prts$clearMiningTablesBeforeRead(CompoundTag tag, HolderLookup.Provider registries,
                                                  boolean clientPacket, CallbackInfo ci) {
        if (this.centerMiningPositions != null) {
            this.centerMiningPositions.clear();
        }
        if (this.visitedPositions != null) {
            this.visitedPositions.clear();
        }
    }

    @WrapMethod(method = "updateMiningBlocks()V", remap = false)
    private void prts$serializeMiningScratch(Operation<Void> original) {
        synchronized (PRTS_MINING_LOCK) {
            original.call();
        }
    }

    @WrapOperation(method = "updateMiningBlocks()V", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/offroad/content/blocks/borehead_bearing/BoreheadBearingBlockEntity;TEMP_CURSOR:Lnet/minecraft/core/BlockPos$MutableBlockPos;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private BlockPos.MutableBlockPos prts$tlCursor(Operation<BlockPos.MutableBlockPos> original) {
        return PRTS_CURSOR.get();
    }

    @WrapOperation(method = "updateMiningBlocks()V", at = @At(value = "FIELD",
        target = "Ldev/ryanhcode/offroad/content/blocks/borehead_bearing/BoreheadBearingBlockEntity;TEMP_POSITION:Lorg/joml/Vector3d;",
        opcode = Opcodes.GETSTATIC), remap = false)
    private Vector3d prts$tlPosition(Operation<Vector3d> original) {
        return PRTS_POS.get();
    }
}
