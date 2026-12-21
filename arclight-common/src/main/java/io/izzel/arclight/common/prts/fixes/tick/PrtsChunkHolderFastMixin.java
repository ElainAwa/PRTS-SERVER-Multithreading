/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/** Caches ChunkHolder ticking-chunk references and dirty-broadcast state so ServerChunkCache
 * tickChunks skips CompletableFuture.getNow(), CallbackInfoReturnable allocation, and BitSet
 * pointer chases on unchanged chunks. */
@Mixin(ChunkHolder.class)
public abstract class PrtsChunkHolderFastMixin
        implements io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.DirtyBroadcastBridge {

    @Shadow
    @Final
    public static ChunkResult<LevelChunk> UNLOADED_LEVEL_CHUNK;

    @Shadow
    @Final
    public ChunkHolder.PlayerProvider playerProvider;

    @Shadow
    public abstract CompletableFuture<ChunkResult<LevelChunk>> getTickingChunkFuture();

    @Shadow
    public abstract CompletableFuture<ChunkResult<LevelChunk>> getFullChunkFuture();

    @Unique
    private volatile boolean prts$dirtyBroadcast;

    @Unique
    private final AtomicBoolean prts$enqueuedForBroadcast = new AtomicBoolean();

    @Unique
    private final AtomicBoolean prts$fullBroadcastHookArmed = new AtomicBoolean();

    @Unique
    private volatile LevelChunk prts$cachedTickingChunk;

    @Override
    public boolean prts$isDirtyBroadcast() {
        return this.prts$dirtyBroadcast;
    }

    @Override
    public LevelChunk prts$peekTickingChunk() {
        return this.prts$cachedTickingChunk;
    }

    @Override
    public void prts$clearBroadcastEnqueue() {
        this.prts$enqueuedForBroadcast.set(false);
    }

    @Override
    public boolean prts$tryRequeueDirtyBroadcast() {
        return this.prts$enqueuedForBroadcast.compareAndSet(false, true);
    }

    @Override
    public LevelChunk prts$resolveBroadcastChunk() {
        LevelChunk ticking = this.getTickingChunk();
        if (ticking != null) {
            return ticking;
        }
        return this.getFullChunkFuture().getNow(UNLOADED_LEVEL_CHUNK).orElse(null);
    }

    @Unique
    private void prts$markDirtyAndEnqueue() {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        this.prts$dirtyBroadcast = true;
        if (this.prts$resolveBroadcastChunk() == null) {
            CompletableFuture<ChunkResult<LevelChunk>> fullFuture = this.getFullChunkFuture();
            if (fullFuture == null) {
                return;
            }
            if (!fullFuture.isDone()) {
                if (this.prts$fullBroadcastHookArmed.compareAndSet(false, true)) {
                    fullFuture.whenComplete((res, err) -> {
                        this.prts$fullBroadcastHookArmed.set(false);
                        if (err == null && res != null && res.orElse(null) != null && this.prts$dirtyBroadcast) {
                            this.prts$markDirtyAndEnqueue();
                        }
                    });
                }
                return;
            }
            if (fullFuture.getNow(UNLOADED_LEVEL_CHUNK).orElse(null) == null) {
                return;
            }
        }
        if (this.prts$enqueuedForBroadcast.compareAndSet(false, true)) {
            if ((Object) this.playerProvider instanceof io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid.SpatialTrackerBridge stb) {
                stb.prts$enqueueDirtyHolder((ChunkHolder) (Object) this);
            } else {
                this.prts$enqueuedForBroadcast.set(false);
            }
        }
    }

    @Inject(method = "blockChanged(Lnet/minecraft/core/BlockPos;)V", at = @At("HEAD"))
    private void prts$markBlockDirty(BlockPos pos, CallbackInfo ci) {
        this.prts$markDirtyAndEnqueue();
    }

    @Inject(method = "sectionLightChanged(Lnet/minecraft/world/level/LightLayer;I)V", at = @At("HEAD"))
    private void prts$markLightDirty(LightLayer layer, int sectionY, CallbackInfo ci) {
        this.prts$markDirtyAndEnqueue();
    }

    @Inject(method = "broadcastChanges(Lnet/minecraft/world/level/chunk/LevelChunk;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$skipCleanBroadcast(LevelChunk chunk, CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        if (!this.prts$dirtyBroadcast) {
            ci.cancel();
            return;
        }
        this.prts$dirtyBroadcast = false;
        this.prts$enqueuedForBroadcast.set(false);
    }

    /**
     * @author prts
     * @reason Return cached ticking LevelChunk with zero CallbackInfoReturnable allocation while
     *     keeping exact vanilla CompletableFuture.getNow fallback.
     */
    @Overwrite
    public LevelChunk getTickingChunk() {
        if (KernelSettings.entityOrChunkParallelFast()) {
            LevelChunk cached = this.prts$cachedTickingChunk;
            if (cached != null) {
                return cached;
            }
        }
        LevelChunk result = this.getTickingChunkFuture().getNow(UNLOADED_LEVEL_CHUNK).orElse(null);
        if (result != null) {
            this.prts$cachedTickingChunk = result;
        }
        return result;
    }

    @Inject(method = "updateFutures(Lnet/minecraft/server/level/ChunkMap;Ljava/util/concurrent/Executor;)V",
        at = @At("RETURN"))
    private void prts$refreshCachedTickingChunk(ChunkMap map, Executor executor, CallbackInfo ci) {
        this.prts$cachedTickingChunk = this.getTickingChunkFuture().getNow(UNLOADED_LEVEL_CHUNK).orElse(null);
        if (this.prts$dirtyBroadcast) {
            this.prts$markDirtyAndEnqueue();
        }
    }
}
