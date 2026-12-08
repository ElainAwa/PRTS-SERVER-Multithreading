/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkParallelRuntime;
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
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
        if (executor == null) {
            return chunks;
        }
        long startedNs = System.nanoTime();
        int count = chunks.size();
        ClientboundLevelChunkWithLightPacket[] built = new ClientboundLevelChunkWithLightPacket[count];
        CountDownLatch latch = new CountDownLatch(count - 1);
        for (int i = 1; i < count; i++) {
            final int index = i;
            final LevelChunk chunk = chunks.get(index);
            boolean accepted = executor.submit(ChunkColdExecutor.Priority.URGENT, () -> {
                try {
                    built[index] = new ClientboundLevelChunkWithLightPacket(chunk, lightEngine, null, null);
                } catch (Throwable ignored) {
                    // Fall back to direct main-thread construction in sendChunk if worker construction fails.
                } finally {
                    latch.countDown();
                }
            });
            if (!accepted) {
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
    }
}
