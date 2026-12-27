/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.SendDelayAction;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.chunk.PlayerFlightPredictor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.light.LightParallelRuntime;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Parallelizes multi-chunk {@link ClientboundLevelChunkWithLightPacket} serialization during
 * {@link PlayerChunkSender#sendNextChunks} across {@link ChunkColdExecutor} while preserving exact
 * vanilla batch framing, chunk order, and NeoForge send hooks. Because the server thread blocks
 * inside the batch preparation window and every chunk in one batch is distinct, no concurrent
 * {@code PalettedContainer} mutation can race with packet building.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PlayerChunkSender.class)
public abstract class PrtsPlayerChunkSenderMixin {

    @Shadow
    @Final
    private LongSet pendingChunks;

    @Shadow
    @Final
    private boolean memoryConnection;

    @Shadow
    private float batchQuota;

    @Shadow
    private float desiredChunksPerTick;

    @Shadow
    private int unacknowledgedBatches;

    @Shadow
    private int maxUnacknowledgedBatches;

    @Unique
    private String prts$activeWorldId;

    @Unique
    private int prts$activePlayerId = -1;

    @Unique
    private boolean prts$directionalActive;

    @Inject(method = "sendNextChunks", at = @At("HEAD"), cancellable = true, require = 1)
    private void prts$prepareDirectionalAdaptiveSend(ServerPlayer player, CallbackInfo ci) {
        this.prts$directionalActive = false;
        this.prts$activeWorldId = null;
        this.prts$activePlayerId = -1;
        if (player == null) {
            return;
        }
        if (!KernelSettings.chunkParallelFast()) {
            try {
                String worldId = player.serverLevel().dimension().location().toString();
                if (SendDelayAction.shouldDefer(worldId, this.pendingChunks.size())) {
                    ci.cancel();
                }
            } catch (Throwable ignored) {
                // fail open: an observer failure must never withhold the host send pass
            }
            return;
        }
        ServerLevel level = player.serverLevel();
        String worldId = level.dimension().location().toString();
        int playerId = player.getId();
        int viewDist = Math.max(2, level.getServer().getPlayerList().getViewDistance());
        PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
        predictor.updatePlayer(worldId, playerId, player.getX() / 16.0, player.getZ() / 16.0,
            viewDist, level.getGameTime());
        double speed = predictor.speedForPlayer(worldId, playerId);
        this.prts$activeWorldId = worldId;
        this.prts$activePlayerId = playerId;
        this.prts$directionalActive = speed > 0.05;
        if (!this.memoryConnection) {
            if (this.maxUnacknowledgedBatches < 20) {
                this.maxUnacknowledgedBatches = 20;
            }
            if (this.unacknowledgedBatches < this.maxUnacknowledgedBatches - 2
                && (speed > 0.08 || this.pendingChunks.size() >= 64)) {
                float adaptiveFloor = (float) Math.min(64.0, Math.max(16.0, speed * 128.0));
                if (this.desiredChunksPerTick < adaptiveFloor) {
                    this.desiredChunksPerTick = adaptiveFloor;
                }
            }
        }
    }

    @Unique
    private static final boolean PRTS_DEFER_COLLECT_TO_VANILLA = prts$hasThirdPartyChunkSenderHook();

    @Unique
    private static boolean prts$hasThirdPartyChunkSenderHook() {
        try {
            Class.forName("ydmsama.hundred_years_war.main.settlement.ChunkDisplaySession",
                false, PlayerChunkSender.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    /** Replaces boxed Java Streams and Guava Comparators.least with a primitive scan while keeping
     * vanilla bytecode intact for mods that inject into collectChunksToSend. */
    @Inject(method = "collectChunksToSend", at = @At("HEAD"), cancellable = true)
    private void prts$fastCollectChunksToSend(
        ChunkMap chunkMap, ChunkPos center, CallbackInfoReturnable<List<LevelChunk>> cir) {
        if (PRTS_DEFER_COLLECT_TO_VANILLA) {
            return;
        }
        int limit = net.minecraft.util.Mth.floor(this.batchQuota);
        int size = this.pendingChunks.size();
        if (size == 0 || limit <= 0) {
            cir.setReturnValue(List.of());
            return;
        }
        List<LevelChunk> result;
        if (this.memoryConnection || size <= limit) {
            result = new ArrayList<>(size);
            var it = this.pendingChunks.iterator();
            while (it.hasNext()) {
                LevelChunk lc = chunkMap.getChunkToSend(it.nextLong());
                if (lc != null) {
                    result.add(lc);
                }
            }
            if (result.size() > 1) {
                if (this.prts$directionalActive && this.prts$activeWorldId != null) {
                    String wid = this.prts$activeWorldId;
                    int pid = this.prts$activePlayerId;
                    PlayerFlightPredictor predictor = PlayerFlightPredictor.instance();
                    result.sort((a, b) -> Integer.compare(
                        predictor.scoreForPlayer(wid, pid, center.x, center.z, a.getPos().x, a.getPos().z),
                        predictor.scoreForPlayer(wid, pid, center.x, center.z, b.getPos().x, b.getPos().z)));
                } else {
                    result.sort((a, b) -> Integer.compare(
                        center.distanceSquared(a.getPos()), center.distanceSquared(b.getPos())));
                }
            }
        } else {
            LevelChunk[] ready = new LevelChunk[size];
            int[] dists = new int[size];
            int n = 0;
            boolean directional = this.prts$directionalActive && this.prts$activeWorldId != null;
            String wid = this.prts$activeWorldId;
            int pid = this.prts$activePlayerId;
            PlayerFlightPredictor predictor = directional ? PlayerFlightPredictor.instance() : null;
            var it = this.pendingChunks.iterator();
            while (it.hasNext()) {
                long packed = it.nextLong();
                LevelChunk lc = chunkMap.getChunkToSend(packed);
                if (lc != null) {
                    ready[n] = lc;
                    dists[n] = directional
                        ? predictor.scoreForPlayer(wid, pid, center.x, center.z,
                            ChunkPos.getX(packed), ChunkPos.getZ(packed))
                        : center.distanceSquared(packed);
                    n++;
                }
            }
            if (n == 0) {
                cir.setReturnValue(List.of());
                return;
            }
            int take = Math.min(limit, n);
            result = new ArrayList<>(take);
            for (int i = 0; i < take; i++) {
                int best = i;
                int bestD = dists[i];
                for (int j = i + 1; j < n; j++) {
                    if (dists[j] < bestD) {
                        best = j;
                        bestD = dists[j];
                    }
                }
                if (best != i) {
                    LevelChunk tc = ready[i];
                    ready[i] = ready[best];
                    ready[best] = tc;
                    dists[best] = dists[i];
                    dists[i] = bestD;
                }
                result.add(ready[i]);
            }
        }
        for (int i = 0, rn = result.size(); i < rn; i++) {
            this.pendingChunks.remove(result.get(i).getPos().toLong());
        }
        cir.setReturnValue(result);
    }

    @Unique
    private static final ClassValue<Boolean> PRTS_VANILLA_BE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    @Unique
    private static boolean prts$hasOnlyVanillaBlockEntities(LevelChunk chunk) {
        var blockEntities = chunk.getBlockEntities();
        if (blockEntities.isEmpty()) {
            return true;
        }
        for (var be : blockEntities.values()) {
            if (be != null && !PRTS_VANILLA_BE.get(be.getClass())) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private static long prts$chunkBlockRev(LevelChunk chunk, net.minecraft.server.level.ChunkHolder holder) {
        long dirty = (Object) chunk instanceof io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime.DirtyRevision dr
            ? dr.prts$dirtyRevision() : 0L;
        long holderRev = (Object) holder instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.DirtyBroadcastBridge db
            ? db.prts$blockRevision() : 0L;
        return dirty ^ (holderRev * 31L);
    }

    @Unique
    private static long prts$chunkLightRev(net.minecraft.server.level.ChunkHolder holder) {
        return (Object) holder instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.DirtyBroadcastBridge db
            ? db.prts$lightRevision() : 0L;
    }

    @Unique
    private static final ThreadLocal<Map<Long, ClientboundLevelChunkWithLightPacket>> PRTS_PREBUILT =
        new ThreadLocal<>();

    @Unique
    private final Map<Long, Integer> prts$halfLitRetries = new HashMap<>();

    @WrapOperation(method = "sendNextChunks",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/PlayerChunkSender;collectChunksToSend(Lnet/minecraft/server/level/ChunkMap;Lnet/minecraft/world/level/ChunkPos;)Ljava/util/List;"))
    private List<LevelChunk> prts$parallelBuildChunkPackets(
            PlayerChunkSender instance, ChunkMap chunkMap, ChunkPos center,
            Operation<List<LevelChunk>> original) {
        List<LevelChunk> chunks = original.call(instance, chunkMap, center);
        if (!KernelSettings.chunkParallel() || chunks.isEmpty()) {
            return chunks;
        }
        String worldId = chunkMap.level.dimension().location().toString();
        long gameTime = chunkMap.level.getGameTime();
        LightParallelRuntime lightRuntime = LightParallelRuntime.instance();
        LevelLightEngine lightEngine = chunkMap.level.getLightEngine();
        List<LevelChunk> readyChunks = null;
        boolean nudgedLight = false;
        for (int i = 0; i < chunks.size(); i++) {
            LevelChunk candidate = chunks.get(i);
            long packed = candidate.getPos().toLong();
            if (lightRuntime.isChunkHalfLit(worldId, packed)) {
                int attempts = this.prts$halfLitRetries.getOrDefault(packed, 0);
                if (attempts < 2) {
                    this.prts$halfLitRetries.put(packed, attempts + 1);
                    this.pendingChunks.add(packed);
                    lightRuntime.noteHalfLitDeferral();
                    if (!nudgedLight && lightEngine instanceof ThreadedLevelLightEngine threaded) {
                        threaded.tryScheduleUpdate();
                        nudgedLight = true;
                    }
                    if (readyChunks == null) {
                        readyChunks = new ArrayList<>(chunks.subList(0, i));
                    }
                    continue;
                }
            }
            this.prts$halfLitRetries.remove(packed);
            if (readyChunks != null) {
                readyChunks.add(candidate);
            }
        }
        if (readyChunks != null) {
            chunks = readyChunks;
        }
        if (chunks.isEmpty()) {
            return chunks;
        }
        int count = chunks.size();
        ClientboundLevelChunkWithLightPacket[] built = new ClientboundLevelChunkWithLightPacket[count];
        long[] blockRevs = new long[count];
        long[] lightRevs = new long[count];
        int[] offloadIdx = new int[count];
        int offloadCount = 0;
        PrtsChunkMapAccessor mapAccessor = (Object) chunkMap instanceof PrtsChunkMapAccessor a ? a : null;
        for (int i = 0; i < count; i++) {
            LevelChunk lc = chunks.get(i);
            long key = lc.getPos().toLong();
            net.minecraft.server.level.ChunkHolder holder = mapAccessor == null ? null : mapAccessor.prts$visibleChunk(key);
            long bRev = prts$chunkBlockRev(lc, holder);
            long lRev = prts$chunkLightRev(holder);
            blockRevs[i] = bRev;
            lightRevs[i] = lRev;
            ClientboundLevelChunkWithLightPacket cached =
                io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkPacketShareCache
                    .get(worldId, key, gameTime, bRev, lRev);
            if (cached != null) {
                built[i] = cached;
            } else if (prts$hasOnlyVanillaBlockEntities(lc)) {
                offloadIdx[offloadCount++] = i;
            }
        }
        boolean nestedWorker = io.izzel.arclight.common.prts.kernel.domain.player.PlayerRegionParallelRuntime.isWorkerActive()
            || Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread;
        long startedNs = System.nanoTime();
        if (!nestedWorker && offloadCount >= 2) {
            io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.ClonedLightSnapshot[] lightSnaps =
                new io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.ClonedLightSnapshot[offloadCount];
            for (int k = 0; k < offloadCount; k++) {
                LevelChunk lc = chunks.get(offloadIdx[k]);
                lightSnaps[k] = io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.ClonedLightSnapshot
                    .capture(lc.getPos(), lc, lightEngine, null, null);
            }
            io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
                io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().ensurePool();
            if (pool != null && pool.accepting() && pool.count() >= 2) {
                final List<LevelChunk> batch = chunks;
                pool.parallelFor(offloadCount, 1, (from, to) -> {
                    for (int k = from; k < to; k++) {
                        int idx = offloadIdx[k];
                        try {
                            built[idx] = new ClientboundLevelChunkWithLightPacket(
                                batch.get(idx), lightSnaps[k].asDetachedEngine(), null, null);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        }
        Map<Long, ClientboundLevelChunkWithLightPacket> map = null;
        for (int i = 0; i < count; i++) {
            LevelChunk lc = chunks.get(i);
            long key = lc.getPos().toLong();
            ClientboundLevelChunkWithLightPacket pkt = built[i];
            if (pkt == null && !nestedWorker) {
                pkt = new ClientboundLevelChunkWithLightPacket(lc, lightEngine, null, null);
                built[i] = pkt;
            }
            if (pkt != null) {
                io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkPacketShareCache
                    .put(worldId, key, gameTime, blockRevs[i], lightRevs[i], pkt);
                if (map == null) {
                    map = new HashMap<>(count * 2);
                }
                map.put(key, pkt);
            }
        }
        if (map != null) {
            PRTS_PREBUILT.set(map);
        }
        if (!nestedWorker && offloadCount >= 2) {
            ChunkParallelRuntime.instance().recordPacketBatchOffload(System.nanoTime() - startedNs);
        }
        return chunks;
    }

    @WrapOperation(method = "sendChunk",
        at = @At(value = "NEW",
            target = "(Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/lighting/LevelLightEngine;Ljava/util/BitSet;Ljava/util/BitSet;)Lnet/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket;"))
    private static ClientboundLevelChunkWithLightPacket prts$usePrebuiltPacket(
            LevelChunk chunk, LevelLightEngine lightEngine,
            @Nullable BitSet skyLight, @Nullable BitSet blockLight,
            Operation<ClientboundLevelChunkWithLightPacket> original) {
        Map<Long, ClientboundLevelChunkWithLightPacket> prebuilt = PRTS_PREBUILT.get();
        if (prebuilt != null) {
            ClientboundLevelChunkWithLightPacket packet = prebuilt.remove(chunk.getPos().toLong());
            if (packet != null) {
                return packet;
            }
        }
        return original.call(chunk, lightEngine, skyLight, blockLight);
    }

    @Inject(method = "sendNextChunks", at = @At("RETURN"), require = 1)
    private void prts$clearPrebuiltPackets(ServerPlayer player, CallbackInfo ci) {
        PRTS_PREBUILT.remove();
        this.prts$directionalActive = false;
        this.prts$activeWorldId = null;
        this.prts$activePlayerId = -1;
    }
}
