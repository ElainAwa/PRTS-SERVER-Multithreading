/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveManifestVector;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkType;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

/**
 * Fixes premature {@code setUnsaved(false)} clearing in {@link ChunkMap#save}, parallelizes batch
 * {@link ChunkSerializer#write} encoding across {@link ChunkColdExecutor} during
 * {@link ChunkMap#saveAllChunks}, tracks six-level save watermarks ({@code PERSISTED} for periodic
 * saves and {@code DURABLE} after explicit flushes), and freezes five-category save manifests on
 * {@code save-all} and world close.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ChunkMap.class)
public abstract class PrtsChunkDurableSaveMixin {

    @Unique
    private record ActiveSave(String worldId, ChunkAccess chunk, long targetRevision, long saveKey) {
    }

    @Shadow
    @Final
    public ServerLevel level;

    @Shadow
    public volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Unique
    private String prts$saveWorldId;

    @Unique
    private static final ThreadLocal<ActiveSave> PRTS_ACTIVE_SAVE = new ThreadLocal<>();

    @Unique
    private static final ThreadLocal<Map<Long, CompoundTag>> PRTS_PREBUILT_NBT = new ThreadLocal<>();

    @Unique
    private String prts$saveWorldId() {
        String id = this.prts$saveWorldId;
        if (id == null) {
            id = this.level.dimension().location().toString();
            this.prts$saveWorldId = id;
        }
        return id;
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), require = 1)
    private void prts$parallelEncodeDirtyChunks(boolean flush, CallbackInfo ci) {
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        ChunkColdExecutor executor = KernelModule.instance().chunkColdExecutor();
        if (executor == null) {
            return;
        }
        List<ChunkAccess> dirty = new ArrayList<>();
        for (ChunkHolder holder : this.visibleChunkMap.values()) {
            if (!holder.wasAccessibleSinceLastSave()) {
                continue;
            }
            ChunkAccess chunk = holder.getLatestChunk();
            if (chunk != null && chunk.isUnsaved()
                && chunk.getPersistedStatus().getChunkType() == ChunkType.LEVELCHUNK) {
                dirty.add(chunk);
            }
        }
        int count = dirty.size();
        if (count < 2) {
            return;
        }
        CompoundTag[] encoded = new CompoundTag[count];
        CountDownLatch latch = new CountDownLatch(count - 1);
        ChunkColdExecutor.Priority priority = flush
            ? ChunkColdExecutor.Priority.URGENT
            : ChunkColdExecutor.Priority.NEAR;
        for (int i = 1; i < count; i++) {
            final int idx = i;
            final ChunkAccess target = dirty.get(idx);
            boolean accepted = executor.submit(priority, () -> {
                try {
                    encoded[idx] = ChunkSerializer.write(this.level, target);
                } catch (Throwable ignored) {
                    // Fall back to direct main-thread ChunkSerializer.write for mod block entities.
                } finally {
                    latch.countDown();
                }
            });
            if (!accepted) {
                try {
                    encoded[idx] = ChunkSerializer.write(this.level, target);
                } catch (Throwable ignored) {
                    // Main-thread save() will handle serialization and error reporting.
                }
                latch.countDown();
            }
        }
        try {
            encoded[0] = ChunkSerializer.write(this.level, dirty.get(0));
        } catch (Throwable ignored) {
            // Main-thread save() will handle serialization and error reporting.
        }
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
        Map<Long, CompoundTag> cache = new HashMap<>(count * 2);
        for (int i = 0; i < count; i++) {
            if (encoded[i] != null) {
                cache.put(dirty.get(i).getPos().toLong(), encoded[i]);
            }
        }
        PRTS_PREBUILT_NBT.set(cache);
        SaveParallelRuntime.instance().noteParallelSerializeBatch();
    }

    @Inject(method = "saveAllChunks", at = @At("RETURN"), require = 1)
    private void prts$finalizeDurableSaveAll(boolean flush, CallbackInfo ci) {
        PRTS_PREBUILT_NBT.remove();
        if (!KernelSettings.chunkParallel() || !flush) {
            return;
        }
        String worldId = this.prts$saveWorldId();
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markDurableFlush(worldId);
        runtime.freezeManifest(
            worldId,
            SaveManifestVector.EntryPoint.SAVE_ALL,
            this.level.getGameTime(),
            this.visibleChunkMap.size(),
            this.level.getEntities().getAll().spliterator().estimateSize() == Long.MAX_VALUE
                ? 0L : this.level.getEntities().getAll().spliterator().estimateSize(),
            this.visibleChunkMap.size(),
            1L,
            1L);
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkAccess;setUnsaved(Z)V"))
    private void prts$deferClearUnsavedUntilEncoded(ChunkAccess chunk, boolean unsaved,
                                                    Operation<Void> original) {
        if (!KernelSettings.chunkParallel() || unsaved) {
            original.call(chunk, unsaved);
            return;
        }
        String worldId = this.prts$saveWorldId();
        long targetRev = ((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision();
        long saveKey = SaveParallelRuntime.instance().beginSave(worldId, chunk.getPos().toLong(), targetRev);
        PRTS_ACTIVE_SAVE.set(new ActiveSave(worldId, chunk, targetRev, saveKey));
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/storage/ChunkSerializer;write(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;)Lnet/minecraft/nbt/CompoundTag;"))
    private CompoundTag prts$usePrebuiltChunkNbt(ServerLevel serverLevel, ChunkAccess chunk,
                                                 Operation<CompoundTag> original) {
        Map<Long, CompoundTag> prebuilt = PRTS_PREBUILT_NBT.get();
        CompoundTag tag = prebuilt == null ? null : prebuilt.remove(chunk.getPos().toLong());
        if (tag == null) {
            tag = original.call(serverLevel, chunk);
        }
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        if (active != null) {
            SaveParallelRuntime.instance().markEncoded(active.worldId(), active.saveKey());
        }
        return tag;
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkMap;write(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/nbt/CompoundTag;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> prts$trackWatermarkAndRetention(
            ChunkMap instance, ChunkPos pos, CompoundTag tag,
            Operation<CompletableFuture<Void>> original) {
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        CompletableFuture<Void> future = original.call(instance, pos, tag);
        if (active == null) {
            return future;
        }
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markOsAccepted(active.worldId(), active.saveKey());
        ChunkAccess chunk = active.chunk();
        if (((SaveParallelRuntime.DirtyRevision) (Object) chunk).prts$dirtyRevision() == active.targetRevision()) {
            chunk.setUnsaved(false);
        }
        future.whenComplete((ignored, error) -> {
            if (error == null) {
                runtime.markPersisted(active.worldId(), active.saveKey());
            } else {
                runtime.markFailed(active.worldId(), active.saveKey(), error);
                chunk.setUnsaved(true);
            }
        });
        return future;
    }

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("RETURN"), require = 1)
    private void prts$clearActiveSaveContext(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        ActiveSave active = PRTS_ACTIVE_SAVE.get();
        if (active != null) {
            PRTS_ACTIVE_SAVE.remove();
            if (!Boolean.TRUE.equals(cir.getReturnValue())
                && chunk.getPersistedStatus().getChunkType() != ChunkType.LEVELCHUNK) {
                chunk.setUnsaved(false);
            }
        }
    }

    @Inject(method = "close", at = @At("HEAD"), require = 1)
    private void prts$unloadConsistencyBeforeClose(CallbackInfo ci) {
        if (!KernelSettings.chunkParallel()) {
            return;
        }
        String worldId = this.prts$saveWorldId();
        SaveParallelRuntime runtime = SaveParallelRuntime.instance();
        runtime.markDurableFlush(worldId);
        runtime.freezeManifest(
            worldId,
            SaveManifestVector.EntryPoint.UNLOAD,
            this.level.getGameTime(),
            this.visibleChunkMap.size(),
            0L,
            this.visibleChunkMap.size(),
            1L,
            1L);
    }

    @Inject(method = "close", at = @At("RETURN"), require = 1)
    private void prts$releaseSaveRuntimeAfterClose(CallbackInfo ci) {
        SaveParallelRuntime.instance().unloadWorld(this.prts$saveWorldId());
    }
}
