/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.owner;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.kernel.domain.chunk.OffThreadChunkReadContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Defers host-sensitive side effects inside ChunkSerializer.read when invoked from an off-thread
 * worker scope, allowing palette/section/tick/heightmap decoding to run off the server thread. */
@Mixin(ChunkSerializer.class)
public abstract class PrtsChunkSerializerOffThreadMixin {

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;reportMisplacedChunk(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/chunk/storage/RegionStorageInfo;)V"))
    private static void prts$deferMisplacedReport(MinecraftServer server, ChunkPos actual, ChunkPos expected,
                                                  RegionStorageInfo info, Operation<Void> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(server, actual, expected, info))) {
            return;
        }
        original.call(server, actual, expected, info);
    }

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/ai/village/poi/PoiManager;checkConsistencyWithBlocks(Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/LevelChunkSection;)V"))
    private static void prts$deferPoiConsistency(PoiManager poiManager, SectionPos sectionPos,
                                                 LevelChunkSection section, Operation<Void> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(poiManager, sectionPos, section))) {
            return;
        }
        original.call(poiManager, sectionPos, section);
    }

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;retainData(Lnet/minecraft/world/level/ChunkPos;Z)V"))
    private static void prts$deferLightRetain(LevelLightEngine lightEngine, ChunkPos pos, boolean retain,
                                              Operation<Void> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(lightEngine, pos, retain))) {
            return;
        }
        original.call(lightEngine, pos, retain);
    }

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;queueSectionData(Lnet/minecraft/world/level/LightLayer;Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/DataLayer;)V"))
    private static void prts$deferLightSection(LevelLightEngine lightEngine, LightLayer layer, SectionPos sectionPos,
                                               DataLayer dataLayer, Operation<Void> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(lightEngine, layer, sectionPos, dataLayer))) {
            return;
        }
        original.call(lightEngine, layer, sectionPos, dataLayer);
    }

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;readAttachmentsFromNBT(Lnet/minecraft/core/HolderLookup$Provider;Lnet/minecraft/nbt/CompoundTag;)V"))
    private static void prts$deferAttachments(ChunkAccess chunk, HolderLookup.Provider registries, CompoundTag tag,
                                              Operation<Void> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(chunk, registries, tag))) {
            return;
        }
        original.call(chunk, registries, tag);
    }

    @WrapOperation(method = "read",
        at = @At(value = "INVOKE", remap = false, target =
            "Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;"))
    private static <T extends Event> T prts$deferChunkDataLoadEvent(IEventBus bus, T event, Operation<T> original) {
        if (OffThreadChunkReadContext.defer(() -> original.call(bus, event))) {
            return event;
        }
        return original.call(bus, event);
    }
}
