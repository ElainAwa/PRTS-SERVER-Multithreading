/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Arrays;

/** Clones live {@link DataLayer} byte arrays during {@link ChunkSerializer#write} so background
 * I/O compression never reads light nibbles being concurrently mutated by the light engine. */
@Mixin(ChunkSerializer.class)
public abstract class PrtsChunkSerializerLightCloneMixin {

    @WrapOperation(method = "write(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;)Lnet/minecraft/nbt/CompoundTag;",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/DataLayer;getData()[B"))
    private static byte[] prts$cloneLightDataForSave(DataLayer layer, Operation<byte[]> original) {
        byte[] raw = original.call(layer);
        if (raw == null) {
            return null;
        }
        return Arrays.copyOf(raw, raw.length);
    }
}
