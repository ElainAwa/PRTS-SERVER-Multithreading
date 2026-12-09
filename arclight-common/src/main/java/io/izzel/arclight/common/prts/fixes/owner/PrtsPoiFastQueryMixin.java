/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.prts.support.PrtsConcurrentLongCollections;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.storage.ChunkIOErrorReporter;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Makes PoiManager empty-chunk caching, loadedChunks, and distanceTracker safe for parallel worker
 * queries while replacing nested stream pipelines in chunk and square queries with direct loops. */
@Mixin(PoiManager.class)
public abstract class PrtsPoiFastQueryMixin extends SectionStorage<PoiSection> {

    @Shadow
    @Final
    @Mutable
    private LongSet loadedChunks;

    @Unique
    private final ConcurrentHashMap.KeySetView<Long, Boolean> prts$emptyChunks =
        ConcurrentHashMap.newKeySet(256);

    @Unique
    private final Object prts$distanceLock = new Object();

    protected PrtsPoiFastQueryMixin(SimpleRegionStorage storage, RegistryAccess registries,
                                    ChunkIOErrorReporter reporter, LevelHeightAccessor height) {
        super(storage, PoiSection::codec, PoiSection::new, registries, reporter, height);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void prts$useConcurrentLoadedChunks(CallbackInfo ci) {
        this.loadedChunks = PrtsConcurrentLongCollections.newConcurrentLongSet(256);
    }

    @Inject(method = "add", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnAdd(BlockPos pos, Holder<PoiType> type, CallbackInfo ci) {
        this.prts$emptyChunks.remove(ChunkPos.asLong(
            SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ())));
    }

    @Inject(method = "onSectionLoad", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnLoad(long sectionKey, CallbackInfo ci) {
        this.prts$emptyChunks.remove(ChunkPos.asLong(
            SectionPos.x(sectionKey), SectionPos.z(sectionKey)));
    }

    @Inject(method = "checkConsistencyWithBlocks", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnCheck(SectionPos sectionPos, LevelChunkSection section,
                                                  CallbackInfo ci) {
        this.prts$emptyChunks.remove(sectionPos.chunk().toLong());
    }

    @WrapMethod(method = "sectionsToVillage")
    private int prts$syncSectionsToVillage(SectionPos pos, Operation<Integer> original) {
        synchronized (this.prts$distanceLock) {
            return original.call(pos);
        }
    }

    @WrapMethod(method = "onSectionLoad")
    private void prts$syncOnSectionLoad(long sectionKey, Operation<Void> original) {
        synchronized (this.prts$distanceLock) {
            original.call(sectionKey);
        }
    }

    // Leaf-only lock on distanceTracker avoids inverting SectionStorage.ioLock -> distanceLock.
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/ai/village/poi/PoiManager$DistanceTracker;runAllUpdates()V"))
    private void prts$syncTickDistanceTracker(@Coerce Object tracker,
                                              Operation<Void> original) {
        synchronized (this.prts$distanceLock) {
            original.call(tracker);
        }
    }

    @WrapOperation(method = "setDirty", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/ai/village/poi/PoiManager$DistanceTracker;update(JIZ)V"))
    private void prts$syncSetDirtyDistanceTracker(@Coerce Object tracker, long key,
                                                  int level, boolean decreasing,
                                                  Operation<Void> original) {
        synchronized (this.prts$distanceLock) {
            original.call(tracker, key, level, decreasing);
        }
    }

    @Inject(method = "getInChunk", at = @At("HEAD"), cancellable = true)
    private void prts$fastGetInChunk(Predicate<Holder<PoiType>> typePredicate, ChunkPos chunkPos,
                                     PoiManager.Occupancy occupancy,
                                     CallbackInfoReturnable<Stream<PoiRecord>> cir) {
        long chunkKey = chunkPos.toLong();
        if (this.prts$emptyChunks.contains(chunkKey)) {
            cir.setReturnValue(Stream.empty());
            return;
        }
        int minY = this.levelHeightAccessor.getMinSection();
        int maxY = this.levelHeightAccessor.getMaxSection();
        boolean anyPresent = false;
        ArrayList<PoiRecord> found = null;
        for (int y = minY; y < maxY; y++) {
            Optional<PoiSection> opt = this.getOrLoad(SectionPos.asLong(chunkPos.x, y, chunkPos.z));
            if (opt.isPresent()) {
                anyPresent = true;
                ArrayList<PoiRecord> target = found;
                if (target == null) {
                    target = new ArrayList<>(4);
                }
                ArrayList<PoiRecord> sink = target;
                opt.get().getRecords(typePredicate, occupancy).forEach(sink::add);
                if (!sink.isEmpty()) {
                    found = sink;
                }
            }
        }
        if (!anyPresent) {
            this.prts$emptyChunks.add(chunkKey);
        }
        cir.setReturnValue(found == null ? Stream.empty() : found.stream());
    }

    @Inject(method = "getInSquare", at = @At("HEAD"), cancellable = true)
    private void prts$fastGetInSquare(Predicate<Holder<PoiType>> typePredicate, BlockPos center,
                                      int radius, PoiManager.Occupancy occupancy,
                                      CallbackInfoReturnable<Stream<PoiRecord>> cir) {
        int chunkRadius = Math.floorDiv(radius, 16) + 1;
        int cx = SectionPos.blockToSectionCoord(center.getX());
        int cz = SectionPos.blockToSectionCoord(center.getZ());
        int centerX = center.getX();
        int centerZ = center.getZ();
        int minY = this.levelHeightAccessor.getMinSection();
        int maxY = this.levelHeightAccessor.getMaxSection();
        ArrayList<PoiRecord> found = null;
        for (int z = cz - chunkRadius; z <= cz + chunkRadius; z++) {
            for (int x = cx - chunkRadius; x <= cx + chunkRadius; x++) {
                long chunkKey = ChunkPos.asLong(x, z);
                if (this.prts$emptyChunks.contains(chunkKey)) {
                    continue;
                }
                boolean anyPresent = false;
                for (int y = minY; y < maxY; y++) {
                    Optional<PoiSection> opt = this.getOrLoad(SectionPos.asLong(x, y, z));
                    if (opt.isPresent()) {
                        anyPresent = true;
                        ArrayList<PoiRecord> target = found;
                        if (target == null) {
                            target = new ArrayList<>(8);
                        }
                        ArrayList<PoiRecord> sink = target;
                        opt.get().getRecords(typePredicate, occupancy).forEach(record -> {
                            BlockPos pos = record.getPos();
                            if (Math.abs(pos.getX() - centerX) <= radius
                                && Math.abs(pos.getZ() - centerZ) <= radius) {
                                sink.add(record);
                            }
                        });
                        if (!sink.isEmpty()) {
                            found = sink;
                        }
                    }
                }
                if (!anyPresent) {
                    this.prts$emptyChunks.add(chunkKey);
                }
            }
        }
        cir.setReturnValue(found == null ? Stream.empty() : found.stream());
    }
}
