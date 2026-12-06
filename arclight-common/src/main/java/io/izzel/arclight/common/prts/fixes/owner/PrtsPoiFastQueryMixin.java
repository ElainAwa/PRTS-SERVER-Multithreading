/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Caches loaded empty POI chunk columns in a lock-free primitive set snapshot and replaces nested
 * stream pipelines in PoiManager square and chunk queries with direct section loops while preserving
 * exact query results and invalidation. */
@Mixin(PoiManager.class)
public abstract class PrtsPoiFastQueryMixin extends SectionStorage<PoiSection> {

    @Unique
    private final Object prts$emptyLock = new Object();

    @Unique
    private volatile LongOpenHashSet prts$emptyChunks = new LongOpenHashSet(0);

    protected PrtsPoiFastQueryMixin(SimpleRegionStorage storage, RegistryAccess registries,
                                    ChunkIOErrorReporter reporter, LevelHeightAccessor height) {
        super(storage, PoiSection::codec, PoiSection::new, registries, reporter, height);
    }

    @Unique
    private void prts$markEmptyChunk(long chunkKey) {
        if (this.prts$emptyChunks.contains(chunkKey)) {
            return;
        }
        synchronized (this.prts$emptyLock) {
            LongOpenHashSet cur = this.prts$emptyChunks;
            if (cur.contains(chunkKey)) {
                return;
            }
            LongOpenHashSet next = cur.clone();
            next.add(chunkKey);
            this.prts$emptyChunks = next;
        }
    }

    @Unique
    private void prts$invalidateEmptyChunk(long chunkKey) {
        if (!this.prts$emptyChunks.contains(chunkKey)) {
            return;
        }
        synchronized (this.prts$emptyLock) {
            LongOpenHashSet cur = this.prts$emptyChunks;
            if (!cur.contains(chunkKey)) {
                return;
            }
            LongOpenHashSet next = cur.clone();
            next.remove(chunkKey);
            this.prts$emptyChunks = next;
        }
    }

    @Inject(method = "add", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnAdd(BlockPos pos, Holder<PoiType> type, CallbackInfo ci) {
        this.prts$invalidateEmptyChunk(ChunkPos.asLong(
            SectionPos.blockToSectionCoord(pos.getX()),
            SectionPos.blockToSectionCoord(pos.getZ())));
    }

    @Inject(method = "onSectionLoad", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnLoad(long sectionKey, CallbackInfo ci) {
        this.prts$invalidateEmptyChunk(ChunkPos.asLong(
            SectionPos.x(sectionKey), SectionPos.z(sectionKey)));
    }

    @Inject(method = "checkConsistencyWithBlocks", at = @At("HEAD"))
    private void prts$invalidateEmptyChunkOnCheck(SectionPos sectionPos, LevelChunkSection section,
                                                  CallbackInfo ci) {
        this.prts$invalidateEmptyChunk(sectionPos.chunk().toLong());
    }

    // Skips empty chunk columns in O(1) and avoids IntStream.boxed/flatMap pipelines on loaded chunks.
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
            this.prts$markEmptyChunk(chunkKey);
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
        LongOpenHashSet empty = this.prts$emptyChunks;
        ArrayList<PoiRecord> found = null;
        for (int z = cz - chunkRadius; z <= cz + chunkRadius; z++) {
            for (int x = cx - chunkRadius; x <= cx + chunkRadius; x++) {
                long chunkKey = ChunkPos.asLong(x, z);
                if (empty.contains(chunkKey)) {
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
                    this.prts$markEmptyChunk(chunkKey);
                    empty = this.prts$emptyChunks;
                }
            }
        }
        cir.setReturnValue(found == null ? Stream.empty() : found.stream());
    }
}
