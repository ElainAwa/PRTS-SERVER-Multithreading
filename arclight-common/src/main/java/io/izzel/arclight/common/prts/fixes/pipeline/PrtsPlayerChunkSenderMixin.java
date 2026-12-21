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

    /**
     * @author PRTS
     * @reason Replace boxed Java Streams and Guava Comparators.least in collectChunksToSend with a
     *     primitive chessboard-distance scan when parallel execution is enabled.
     */
    @org.spongepowered.asm.mixin.Overwrite
    private List<LevelChunk> collectChunksToSend(ChunkMap chunkMap, ChunkPos center) {
        int limit = net.minecraft.util.Mth.floor(this.batchQuota);
        int size = this.pendingChunks.size();
        if (size == 0 || limit <= 0) {
            return List.of();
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
                return List.of();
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
        return result;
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
        if (chunks.size() < 2) {
            return chunks;
        }
        long startedNs = System.nanoTime();
        int count = chunks.size();
        ClientboundLevelChunkWithLightPacket[] built = new ClientboundLevelChunkWithLightPacket[count];
        io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
            io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().ensurePool();
        if (pool != null && pool.accepting() && pool.count() >= 2) {
            // Serialize chunk packets on the synchronous WorkerPool so the server thread never
            // waits behind long-running background worldgen tasks in ChunkColdExecutor.
            final List<LevelChunk> batch = chunks;
            pool.parallelFor(count, 1, (from, to) -> {
                for (int i = from; i < to; i++) {
                    try {
                        built[i] = new ClientboundLevelChunkWithLightPacket(batch.get(i), lightEngine, null, null);
                    } catch (Throwable ignored) {
                        // Fall back to direct main-thread construction in sendChunk if worker construction fails.
                    }
                }
            });
        } else {
            java.util.concurrent.ExecutorService ioPool = net.minecraft.Util.ioPool();
            if (ioPool == null || ioPool.isShutdown() || ioPool.isTerminated()) {
                return chunks;
            }
            CountDownLatch latch = new CountDownLatch(count - 1);
            for (int i = 1; i < count; i++) {
                final int index = i;
                final LevelChunk chunk = chunks.get(index);
                try {
                    ioPool.execute(() -> {
                        try {
                            built[index] = new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
                        } catch (Throwable ignored) {
                            // Fall back to direct main-thread construction in sendChunk if worker construction fails.
                        } finally {
                            latch.countDown();
                        }
                    });
                } catch (Throwable rejected) {
                    built[index] = new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
                    latch.countDown();
                }
            }
            built[0] = new ClientboundLevelChunkWithLightPacket(chunks.get(0), lightEngine, null, null);
            boolean interrupted = false;
            while (true) {
                try {
                    latch.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        Map<Long, ClientboundLevelChunkWithLightPacket> map = new HashMap<>(count * 2);
        for (int i = 0; i < count; i++) {
            if (built[i] != null) {
                map.put(chunks.get(i).getPos().toLong(), built[i]);
            }
        }
        PRTS_PREBUILT.set(map);
        ChunkParallelRuntime.instance().recordPacketBatchOffload(System.nanoTime() - startedNs);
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
