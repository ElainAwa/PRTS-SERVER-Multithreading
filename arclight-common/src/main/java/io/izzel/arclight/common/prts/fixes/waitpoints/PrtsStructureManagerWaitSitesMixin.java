/* SPDX-License-Identifier: GPL-3.0-or-later */
/* Times structure queries and serves off-thread misses via OwnerReadDemand cache and urgent preheat. */
package io.izzel.arclight.common.prts.fixes.waitpoints;

import com.google.common.collect.ImmutableList;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand;
import io.izzel.arclight.common.prts.support.PrtsWaitSites;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.StructureAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(StructureManager.class)
public abstract class PrtsStructureManagerWaitSitesMixin {

    @Shadow @Final private LevelAccessor level;

    @Shadow
    public abstract StructureStart getStartForStructure(SectionPos sectionPos, Structure structure,
                                                        StructureAccess chunk);

    @Shadow
    public abstract void fillStartsForStructure(Structure structure, LongSet references,
                                                Consumer<StructureStart> consumer);

    @Unique
    private boolean prts$isParallelTickWorker() {
        return this.level instanceof ServerLevel
            && Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt
            && wt.chunkDemandActive;
    }

    @Unique
    private ChunkAccess prts$lookupOrPreheat(int cx, int cz, ChunkStatus status) {
        ChunkAccess resident = this.level.getChunk(cx, cz, status, false);
        if (resident != null) {
            return resident;
        }
        return OwnerReadDemand.lookupOrPreheatStructureChunk(
            ((ServerLevel) this.level).getChunkSource(), cx, cz, status);
    }

    @Inject(method = "startsForStructure(Lnet/minecraft/world/level/ChunkPos;"
        + "Ljava/util/function/Predicate;)Ljava/util/List;", at = @At("HEAD"), cancellable = true)
    private void prts$openStartsForChunkPos(ChunkPos pos, Predicate<Structure> filter,
                                            CallbackInfoReturnable<List<StructureStart>> cir) {
        PrtsWaitSites.begin(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_CHUNK_POS);
        if (prts$isParallelTickWorker()) {
            ChunkAccess refChunk = prts$lookupOrPreheat(pos.x, pos.z, ChunkStatus.STRUCTURE_REFERENCES);
            if (refChunk == null) {
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_CHUNK_POS);
                cir.setReturnValue(List.of());
                return;
            }
            if (this.level.getChunk(pos.x, pos.z, ChunkStatus.STRUCTURE_REFERENCES, false) == null) {
                Map<Structure, LongSet> allRefs = refChunk.getAllReferences();
                ImmutableList.Builder<StructureStart> out = ImmutableList.builder();
                for (Map.Entry<Structure, LongSet> entry : allRefs.entrySet()) {
                    Structure structure = entry.getKey();
                    if (filter.test(structure)) {
                        this.fillStartsForStructure(structure, entry.getValue(), out::add);
                    }
                }
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_CHUNK_POS);
                cir.setReturnValue(out.build());
            }
        }
    }

    @Inject(method = "startsForStructure(Lnet/minecraft/world/level/ChunkPos;"
        + "Ljava/util/function/Predicate;)Ljava/util/List;", at = @At("RETURN"))
    private void prts$closeStartsForChunkPos(ChunkPos pos, Predicate<Structure> filter,
                                             CallbackInfoReturnable<List<StructureStart>> cir) {
        PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_CHUNK_POS);
    }

    @Inject(method = "startsForStructure(Lnet/minecraft/core/SectionPos;"
        + "Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;",
        at = @At("HEAD"), cancellable = true)
    private void prts$openStartsForSection(SectionPos pos, Structure structure,
                                           CallbackInfoReturnable<List<StructureStart>> cir) {
        PrtsWaitSites.begin(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_SECTION);
        if (prts$isParallelTickWorker()) {
            ChunkAccess refChunk = prts$lookupOrPreheat(pos.x(), pos.z(), ChunkStatus.STRUCTURE_REFERENCES);
            if (refChunk == null) {
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_SECTION);
                cir.setReturnValue(List.of());
                return;
            }
            if (this.level.getChunk(pos.x(), pos.z(), ChunkStatus.STRUCTURE_REFERENCES, false) == null) {
                LongSet refs = refChunk.getReferencesForStructure(structure);
                ImmutableList.Builder<StructureStart> out = ImmutableList.builder();
                this.fillStartsForStructure(structure, refs, out::add);
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_SECTION);
                cir.setReturnValue(out.build());
            }
        }
    }

    @Inject(method = "startsForStructure(Lnet/minecraft/core/SectionPos;"
        + "Lnet/minecraft/world/level/levelgen/structure/Structure;)Ljava/util/List;",
        at = @At("RETURN"))
    private void prts$closeStartsForSection(SectionPos pos, Structure structure,
                                            CallbackInfoReturnable<List<StructureStart>> cir) {
        PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_STARTS_FOR_SECTION);
    }

    @Inject(method = "fillStartsForStructure", at = @At("HEAD"), cancellable = true)
    private void prts$openFillStarts(Structure structure, LongSet references,
                                     Consumer<StructureStart> consumer, CallbackInfo ci) {
        PrtsWaitSites.begin(PrtsWaitSites.STRUCTURE_MANAGER_FILL_STARTS);
        if (prts$isParallelTickWorker()) {
            for (var it = references.iterator(); it.hasNext(); ) {
                long chunkLong = it.nextLong();
                SectionPos sectionPos = SectionPos.of(new ChunkPos(chunkLong), this.level.getMinSection());
                ChunkAccess chunk = prts$lookupOrPreheat(sectionPos.x(), sectionPos.z(),
                    ChunkStatus.STRUCTURE_STARTS);
                if (chunk == null) {
                    continue;
                }
                StructureStart start = this.getStartForStructure(sectionPos, structure, chunk);
                if (start != null && start.isValid()) {
                    consumer.accept(start);
                }
            }
            PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_FILL_STARTS);
            ci.cancel();
        }
    }

    @Inject(method = "fillStartsForStructure", at = @At("RETURN"))
    private void prts$closeFillStarts(Structure structure, LongSet references,
                                      Consumer<StructureStart> consumer, CallbackInfo ci) {
        PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_FILL_STARTS);
    }

    @Inject(method = "hasAnyStructureAt", at = @At("HEAD"))
    private void prts$openHasAnyStructureAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        PrtsWaitSites.begin(PrtsWaitSites.STRUCTURE_MANAGER_HAS_ANY_STRUCTURE_AT);
    }

    @Inject(method = "hasAnyStructureAt", at = @At("RETURN"))
    private void prts$closeHasAnyStructureAt(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_HAS_ANY_STRUCTURE_AT);
    }

    @Inject(method = "getAllStructuresAt", at = @At("HEAD"), cancellable = true)
    private void prts$openGetAllStructuresAt(BlockPos pos,
                                             CallbackInfoReturnable<Map<Structure, LongSet>> cir) {
        PrtsWaitSites.begin(PrtsWaitSites.STRUCTURE_MANAGER_GET_ALL_STRUCTURES_AT);
        if (prts$isParallelTickWorker()) {
            int cx = pos.getX() >> 4;
            int cz = pos.getZ() >> 4;
            ChunkAccess refChunk = prts$lookupOrPreheat(cx, cz, ChunkStatus.STRUCTURE_REFERENCES);
            if (refChunk == null) {
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_GET_ALL_STRUCTURES_AT);
                cir.setReturnValue(Map.of());
                return;
            }
            if (this.level.getChunk(cx, cz, ChunkStatus.STRUCTURE_REFERENCES, false) == null) {
                PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_GET_ALL_STRUCTURES_AT);
                cir.setReturnValue(refChunk.getAllReferences());
            }
        }
    }

    @Inject(method = "getAllStructuresAt", at = @At("RETURN"))
    private void prts$closeGetAllStructuresAt(BlockPos pos,
                                              CallbackInfoReturnable<Map<Structure, LongSet>> cir) {
        PrtsWaitSites.end(PrtsWaitSites.STRUCTURE_MANAGER_GET_ALL_STRUCTURES_AT);
    }
}
