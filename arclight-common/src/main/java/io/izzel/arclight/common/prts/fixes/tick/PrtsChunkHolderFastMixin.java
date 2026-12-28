/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.BitSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/** Caches ChunkHolder ticking-chunk references and dirty-broadcast state, and serializes per-chunk
 * block/light dirty tracking against snapshot broadcast draining so parallel workers never corrupt
 * fastutil ShortOpenHashSet or BitSet state. */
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
    @Final
    private LevelHeightAccessor levelHeightAccessor;

    @Shadow
    private boolean hasChangedSections;

    @Shadow
    @Final
    private ShortSet[] changedBlocksPerSection;

    @Shadow
    @Final
    private BitSet blockChangedLightSectionFilter;

    @Shadow
    @Final
    private BitSet skyChangedLightSectionFilter;

    @Shadow
    @Final
    private LevelLightEngine lightEngine;

    @Shadow
    public abstract CompletableFuture<ChunkResult<LevelChunk>> getTickingChunkFuture();

    @Shadow
    public abstract CompletableFuture<ChunkResult<LevelChunk>> getFullChunkFuture();

    @Shadow
    private void broadcast(List<ServerPlayer> players, Packet<?> packet) {
        throw new AssertionError();
    }

    @Shadow
    private void broadcastBlockEntityIfNeeded(List<ServerPlayer> players, Level level,
                                              BlockPos pos, BlockState state) {
        throw new AssertionError();
    }

    @Unique
    private final Object prts$broadcastLock = new Object();

    @Unique
    private volatile boolean prts$dirtyBroadcast;

    @Unique
    private final AtomicBoolean prts$enqueuedForBroadcast = new AtomicBoolean();

    @Unique
    private final AtomicBoolean prts$fullBroadcastHookArmed = new AtomicBoolean();

    @Unique
    private volatile LevelChunk prts$cachedTickingChunk;

    @Unique
    private final java.util.concurrent.atomic.AtomicLong prts$blockRevision =
        new java.util.concurrent.atomic.AtomicLong(1L);

    @Unique
    private final java.util.concurrent.atomic.AtomicLong prts$lightRevision =
        new java.util.concurrent.atomic.AtomicLong(1L);

    @Override
    public long prts$blockRevision() {
        return this.prts$blockRevision.get();
    }

    @Override
    public long prts$lightRevision() {
        return this.prts$lightRevision.get();
    }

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
    private void prts$enqueueIfDirty() {
        if (!KernelSettings.entityOrChunkParallelFast() || !this.prts$dirtyBroadcast) {
            return;
        }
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
                            this.prts$enqueueIfDirty();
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

    @WrapMethod(method = "blockChanged(Lnet/minecraft/core/BlockPos;)V")
    private void prts$syncBlockChanged(BlockPos pos, Operation<Void> original) {
        this.prts$blockRevision.incrementAndGet();
        if (!KernelSettings.entityOrChunkParallelFast()) {
            original.call(pos);
            return;
        }
        synchronized (this.prts$broadcastLock) {
            original.call(pos);
            this.prts$dirtyBroadcast = true;
        }
        this.prts$enqueueIfDirty();
    }

    @WrapMethod(method = "sectionLightChanged(Lnet/minecraft/world/level/LightLayer;I)V")
    private void prts$syncSectionLightChanged(LightLayer layer, int sectionY, Operation<Void> original) {
        this.prts$lightRevision.incrementAndGet();
        if (!KernelSettings.entityOrChunkParallelFast()) {
            original.call(layer, sectionY);
            return;
        }
        synchronized (this.prts$broadcastLock) {
            original.call(layer, sectionY);
            this.prts$dirtyBroadcast = true;
        }
        this.prts$enqueueIfDirty();
    }

    @Override
    public io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.BroadcastSnapshot
            prts$captureBroadcastSnapshot(LevelChunk chunk) {
        if (!this.prts$dirtyBroadcast) {
            return null;
        }
        BitSet skySnap = null;
        BitSet blockSnap = null;
        ShortSet[] sectionsSnap = null;
        synchronized (this.prts$broadcastLock) {
            this.prts$dirtyBroadcast = false;
            this.prts$enqueuedForBroadcast.set(false);
            if (!this.skyChangedLightSectionFilter.isEmpty() || !this.blockChangedLightSectionFilter.isEmpty()) {
                skySnap = (BitSet) this.skyChangedLightSectionFilter.clone();
                blockSnap = (BitSet) this.blockChangedLightSectionFilter.clone();
                this.skyChangedLightSectionFilter.clear();
                this.blockChangedLightSectionFilter.clear();
            }
            if (this.hasChangedSections) {
                ShortSet[] src = this.changedBlocksPerSection;
                sectionsSnap = new ShortSet[src.length];
                for (int i = 0; i < src.length; i++) {
                    ShortSet set = src[i];
                    if (set != null) {
                        sectionsSnap[i] = set;
                        src[i] = null;
                    }
                }
                this.hasChangedSections = false;
            }
        }
        if (skySnap == null && sectionsSnap == null) {
            return null;
        }
        ChunkPos chunkPos = chunk.getPos();
        io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.ClonedLightSnapshot lightSnap = null;
        List<ServerPlayer> lightPlayers = null;
        if (skySnap != null) {
            lightPlayers = this.playerProvider.getPlayers(chunkPos, true);
            if (!lightPlayers.isEmpty()) {
                lightSnap = io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.ClonedLightSnapshot
                    .capture(chunkPos, this.levelHeightAccessor, this.lightEngine, skySnap, blockSnap);
            } else {
                lightPlayers = null;
            }
        }
        List<ServerPlayer> blockPlayers = null;
        if (sectionsSnap != null) {
            blockPlayers = this.playerProvider.getPlayers(chunkPos, false);
            if (blockPlayers.isEmpty()) {
                blockPlayers = null;
                sectionsSnap = null;
            }
        }
        if (lightSnap == null && sectionsSnap == null) {
            return null;
        }
        return new io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.BroadcastSnapshot(
            (ChunkHolder) (Object) this, chunk, chunkPos, null, lightSnap, lightPlayers,
            blockPlayers, sectionsSnap, this.levelHeightAccessor);
    }

    @Override
    public void prts$sendPreparedBroadcast(
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.BroadcastSnapshot snap) {
        if (snap == null) {
            return;
        }
        if (snap.lightPacket != null && snap.lightPlayers != null) {
            this.broadcast(snap.lightPlayers, snap.lightPacket);
        }
        if (snap.blockPackets != null && snap.blockPlayers != null) {
            List<ServerPlayer> bp = snap.blockPlayers;
            for (int i = 0, n = snap.blockPackets.size(); i < n; i++) {
                this.broadcast(bp, snap.blockPackets.get(i));
            }
            if (snap.bePositions != null) {
                Level level = snap.chunk.getLevel();
                net.minecraft.network.protocol.Packet<?>[] prepared = snap.preparedBePackets;
                boolean[] defer = snap.deferBeToHost;
                for (int i = 0, n = snap.bePositions.size(); i < n; i++) {
                    if (prepared != null && defer != null && i < prepared.length && i < defer.length) {
                        net.minecraft.network.protocol.Packet<?> pkt = prepared[i];
                        if (pkt != null) {
                            this.broadcast(bp, pkt);
                        } else if (defer[i]) {
                            this.broadcastBlockEntityIfNeeded(bp, level, snap.bePositions.get(i), snap.beStates.get(i));
                        }
                    } else {
                        this.broadcastBlockEntityIfNeeded(bp, level, snap.bePositions.get(i), snap.beStates.get(i));
                    }
                }
            }
        }
    }

    @WrapMethod(method = "broadcastChanges(Lnet/minecraft/world/level/chunk/LevelChunk;)V")
    private void prts$syncBroadcastChanges(LevelChunk chunk, Operation<Void> original) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            original.call(chunk);
            return;
        }
        if (!this.prts$dirtyBroadcast) {
            return;
        }
        BitSet skySnap = null;
        BitSet blockSnap = null;
        ShortSet[] sectionsSnap = null;
        // Snapshot and clear under per-holder lock; never hold lock across packet sending or BE update calls.
        synchronized (this.prts$broadcastLock) {
            this.prts$dirtyBroadcast = false;
            this.prts$enqueuedForBroadcast.set(false);
            if (!this.skyChangedLightSectionFilter.isEmpty() || !this.blockChangedLightSectionFilter.isEmpty()) {
                skySnap = (BitSet) this.skyChangedLightSectionFilter.clone();
                blockSnap = (BitSet) this.blockChangedLightSectionFilter.clone();
                this.skyChangedLightSectionFilter.clear();
                this.blockChangedLightSectionFilter.clear();
            }
            if (this.hasChangedSections) {
                ShortSet[] src = this.changedBlocksPerSection;
                sectionsSnap = new ShortSet[src.length];
                for (int i = 0; i < src.length; i++) {
                    ShortSet set = src[i];
                    if (set != null) {
                        sectionsSnap[i] = set;
                        src[i] = null;
                    }
                }
                this.hasChangedSections = false;
            }
        }
        if (skySnap == null && sectionsSnap == null) {
            return;
        }
        Level level = chunk.getLevel();
        ChunkPos chunkPos = chunk.getPos();
        if (skySnap != null) {
            List<ServerPlayer> lightPlayers = this.playerProvider.getPlayers(chunkPos, true);
            if (!lightPlayers.isEmpty()) {
                this.broadcast(lightPlayers, new ClientboundLightUpdatePacket(chunkPos, this.lightEngine, skySnap, blockSnap));
            }
        }
        if (sectionsSnap != null) {
            List<ServerPlayer> blockPlayers = this.playerProvider.getPlayers(chunkPos, false);
            if (!blockPlayers.isEmpty()) {
                for (int i = 0; i < sectionsSnap.length; i++) {
                    ShortSet shortSet = sectionsSnap[i];
                    if (shortSet == null || shortSet.isEmpty()) {
                        continue;
                    }
                    int sectionY = this.levelHeightAccessor.getSectionYFromSectionIndex(i);
                    SectionPos sectionPos = SectionPos.of(chunkPos, sectionY);
                    if (shortSet.size() == 1) {
                        BlockPos blockPos = sectionPos.relativeToBlockPos(shortSet.iterator().nextShort());
                        BlockState blockState = level.getBlockState(blockPos);
                        this.broadcast(blockPlayers, new ClientboundBlockUpdatePacket(blockPos, blockState));
                        this.broadcastBlockEntityIfNeeded(blockPlayers, level, blockPos, blockState);
                    } else {
                        LevelChunkSection section = chunk.getSection(i);
                        ClientboundSectionBlocksUpdatePacket packet =
                            new ClientboundSectionBlocksUpdatePacket(sectionPos, shortSet, section);
                        this.broadcast(blockPlayers, packet);
                        packet.runUpdates((bp, bs) -> this.broadcastBlockEntityIfNeeded(blockPlayers, level, bp, bs));
                    }
                }
            }
        }
    }

    @Shadow
    public abstract LevelChunk getTickingChunk();

    @WrapMethod(method = "getTickingChunk()Lnet/minecraft/world/level/chunk/LevelChunk;")
    private LevelChunk prts$fastGetTickingChunk(Operation<LevelChunk> original) {
        if (KernelSettings.entityOrChunkParallelFast()) {
            LevelChunk cached = this.prts$cachedTickingChunk;
            if (cached != null) {
                return cached;
            }
        }
        LevelChunk result = original.call();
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
            this.prts$enqueueIfDirty();
        }
    }
}
