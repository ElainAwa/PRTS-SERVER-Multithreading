/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Smooths periodic background autosaves ({@code saveEverything(true, false, false)}) across ticks
 * so multi-second chunk and player serialization spikes do not freeze the server thread, while
 * preserving full synchronous persistence on {@code /save-all}, {@code stop}, and flush calls.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(MinecraftServer.class)
public abstract class PrtsIncrementalAutoSaveMixin {

    @Shadow
    private volatile boolean isSaving;

    @Shadow
    private int tickCount;

    @Shadow
    public abstract PlayerList getPlayerList();

    @Shadow
    public abstract Iterable<ServerLevel> getAllLevels();

    @Unique
    private SaveParallelRuntime.IncrementalAutoSaveSession prts$autoSaveSession;

    @Unique
    private SaveParallelRuntime.ChunkMapIncrementalSaveBridge prts$finalizingMap;

    @Unique
    private int prts$lastAutoSaveStepTick = Integer.MIN_VALUE;

    @WrapMethod(method = "saveEverything(ZZZ)Z")
    private boolean prts$smoothPeriodicAutoSave(boolean suppressLog, boolean flush, boolean forced,
                                                Operation<Boolean> original) {
        if (!KernelSettings.chunkParallelFast()
                || !SaveParallelRuntime.incrementalAutoSaveEnabled()
                || !suppressLog || flush || forced) {
            if (this.prts$autoSaveSession != null) {
                this.prts$autoSaveSession.cancel();
                this.prts$autoSaveSession = null;
            }
            // A WorldSaveEvent listener can request a full save inside the incremental finalizer.
            if (this.prts$finalizingMap != null) {
                this.prts$finalizingMap.prts$setSkipChunkPassInIncrementalFinalize(false);
            }
            SaveParallelRuntime.awaitAllPlayerIo();
            return original.call(suppressLog, flush, forced);
        }
        if (this.prts$autoSaveSession == null || this.prts$autoSaveSession.isFinished()) {
            this.prts$autoSaveSession = this.prts$createIncrementalAutoSaveSession();
        }
        this.prts$stepIncrementalAutoSaveTick();
        return true;
    }

    @Inject(method = "tickServer(Ljava/util/function/BooleanSupplier;)V", at = @At("TAIL"))
    private void prts$advanceIncrementalAutoSave(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        if (this.prts$autoSaveSession != null) {
            this.prts$stepIncrementalAutoSaveTick();
        }
    }

    @Inject(method = "stopServer()V", at = @At("HEAD"))
    private void prts$cancelIncrementalAutoSaveOnStop(CallbackInfo ci) {
        if (this.prts$autoSaveSession != null) {
            this.prts$autoSaveSession.cancel();
            this.prts$autoSaveSession = null;
        }
        SaveParallelRuntime.awaitAllPlayerIo();
    }

    @Unique
    private SaveParallelRuntime.IncrementalAutoSaveSession prts$createIncrementalAutoSaveSession() {
        List<Object> players = new ArrayList<>();
        PlayerList pl = this.getPlayerList();
        if (pl != null && (Object) pl instanceof SaveParallelRuntime.SinglePlayerSaveBridge) {
            List<ServerPlayer> online = pl.getPlayers();
            for (int i = 0, n = online.size(); i < n; i++) {
                ServerPlayer sp = online.get(i);
                if (sp != null && sp.connection != null && !sp.hasDisconnected()) {
                    players.add(sp);
                }
            }
        }
        List<SaveParallelRuntime.IncrementalAutoSaveSession.LevelEntry> levels = new ArrayList<>();
        SaveParallelRuntime saveRt = SaveParallelRuntime.instance();
        for (ServerLevel lvl : this.getAllLevels()) {
            if (lvl == null || lvl.noSave) {
                continue;
            }
            String worldId = lvl.dimension().location().toString();
            if (saveRt.isWorldClosing(worldId)) {
                continue;
            }
            long[] keys = (Object) lvl.getChunkSource().chunkMap
                    instanceof SaveParallelRuntime.ChunkMapIncrementalSaveBridge cm
                ? cm.prts$snapshotChunkKeysForIncrementalSave()
                : new long[0];
            levels.add(new SaveParallelRuntime.IncrementalAutoSaveSession.LevelEntry(worldId, lvl, keys));
        }
        return new SaveParallelRuntime.IncrementalAutoSaveSession(players, levels);
    }

    @Unique
    private void prts$stepIncrementalAutoSaveTick() {
        SaveParallelRuntime.IncrementalAutoSaveSession session = this.prts$autoSaveSession;
        if (session == null || session.isFinished()) {
            this.prts$autoSaveSession = null;
            return;
        }
        if (this.prts$lastAutoSaveStepTick == this.tickCount) {
            return;
        }
        this.prts$lastAutoSaveStepTick = this.tickCount;
        PlayerList pl = this.getPlayerList();
        SaveParallelRuntime saveRt = SaveParallelRuntime.instance();
        boolean wasSaving = this.isSaving;
        this.isSaving = true;
        try {
            boolean done = session.step(
                playerObj -> {
                    if (!(playerObj instanceof ServerPlayer sp)
                            || sp.connection == null || sp.hasDisconnected()
                            || !((Object) pl instanceof SaveParallelRuntime.SinglePlayerSaveBridge bridge)) {
                        return false;
                    }
                    bridge.prts$saveSinglePlayer(sp);
                    return true;
                },
                entry -> {
                    if (!(entry.level instanceof ServerLevel lvl)
                            || lvl.noSave || saveRt.isWorldClosing(entry.worldId)
                            || !this.prts$isLevelLoaded(lvl)) {
                        return false;
                    }
                    if ((Object) lvl.getChunkSource().chunkMap
                            instanceof SaveParallelRuntime.ChunkMapIncrementalSaveBridge cm) {
                        entry.chunkCursor = cm.prts$stepIncrementalAutoSave(
                            entry.chunkKeys, entry.chunkCursor,
                            SaveParallelRuntime.IncrementalAutoSaveSession.CHUNK_SCAN_PER_TICK,
                            SaveParallelRuntime.IncrementalAutoSaveSession.CHUNK_DIRTY_ENCODE_PER_TICK);
                    } else {
                        entry.chunkCursor = entry.chunkKeys.length;
                    }
                    return true;
                },
                entry -> {
                    if (!(entry.level instanceof ServerLevel lvl)
                            || lvl.noSave || saveRt.isWorldClosing(entry.worldId)
                            || !this.prts$isLevelLoaded(lvl)) {
                        return;
                    }
                    ServerThreadOwnerPhase.awaitInFlightOnStop(5_000L);
                    SaveParallelRuntime.ChunkMapIncrementalSaveBridge cmBridge =
                        (Object) lvl.getChunkSource().chunkMap
                            instanceof SaveParallelRuntime.ChunkMapIncrementalSaveBridge b
                            ? b : null;
                    this.prts$finalizingMap = cmBridge;
                    if (cmBridge != null) {
                        cmBridge.prts$setSkipChunkPassInIncrementalFinalize(true);
                    }
                    try {
                        // Finalize level via ServerLevel.save(null, false, false) while skipping the
                        // redundant saveAllChunks(false) pass; preserves WorldSaveEvent, saveLevelData,
                        // entityManager.autoSave(), LevelEvent.Save, and multiworld level.dat writes.
                        lvl.save(null, false, false);
                    } finally {
                        this.prts$finalizingMap = null;
                        if (cmBridge != null) {
                            cmBridge.prts$setSkipChunkPassInIncrementalFinalize(false);
                        }
                    }
                });
            // A nested forced save cancels this session and may even install a new one.
            if (done && this.prts$autoSaveSession == session) {
                this.prts$autoSaveSession = null;
                saveRt.noteIncrementalAutoSaveCompleted();
            }
        } finally {
            this.isSaving = wasSaving;
        }
    }

    @Unique
    private boolean prts$isLevelLoaded(ServerLevel target) {
        for (ServerLevel lvl : this.getAllLevels()) {
            if (lvl == target) {
                return true;
            }
        }
        return false;
    }
}
