/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.sugar.Local;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.FileUtil;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Tracks advancement mutations so unchanged incremental autosaves skip redundant Codec encoding,
 * and offloads dirty advancement JSON file writes to the chunk IO pool per player UUID.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PlayerAdvancements.class)
public abstract class PrtsPlayerAdvancementsAsyncMixin {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private static Gson GSON;

    @Shadow
    @Final
    private Path playerSavePath;

    @Shadow
    private ServerPlayer player;

    @Unique
    private boolean prts$dirty = true;

    @Inject(method = "award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
        at = @At("RETURN"))
    private void prts$markDirtyOnAward(AdvancementHolder holder, String criterion,
                                       CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            this.prts$dirty = true;
        }
    }

    @Inject(method = "revoke(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
        at = @At("RETURN"))
    private void prts$markDirtyOnRevoke(AdvancementHolder holder, String criterion,
                                        CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            this.prts$dirty = true;
        }
    }

    @Inject(method = {"reload(Lnet/minecraft/server/ServerAdvancementManager;)V",
        "load(Lnet/minecraft/server/ServerAdvancementManager;)V"}, at = @At("RETURN"))
    private void prts$markDirtyOnReload(ServerAdvancementManager manager, CallbackInfo ci) {
        this.prts$dirty = true;
    }

    @Inject(method = "save()V", at = @At("HEAD"), cancellable = true)
    private void prts$skipCleanIncrementalSave(CallbackInfo ci) {
        UUID asyncUuid = SaveParallelRuntime.activeAsyncPlayerSaveUuid();
        if (asyncUuid != null) {
            if (!this.prts$dirty) {
                ci.cancel();
            }
            return;
        }
        if (this.player != null) {
            SaveParallelRuntime.awaitPlayerIo(this.player.getUUID());
        }
    }

    @Inject(method = "save()V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/FileUtil;createDirectoriesSafe(Ljava/nio/file/Path;)V"),
        cancellable = true)
    private void prts$offloadAdvancementJsonWrite(CallbackInfo ci, @Local JsonElement json) {
        UUID asyncUuid = SaveParallelRuntime.activeAsyncPlayerSaveUuid();
        if (asyncUuid == null) {
            return;
        }
        this.prts$dirty = false;
        Path target = this.playerSavePath;
        ChunkColdExecutor ioExec = KernelModule.instance().chunkIoExecutor();
        SaveParallelRuntime.submitPlayerIo(asyncUuid,
            task -> ioExec.submit(ChunkColdExecutor.Priority.BACKGROUND, task),
            () -> {
                Path tmp = null;
                try {
                    Path parent = target.toAbsolutePath().getParent();
                    if (parent != null) {
                        FileUtil.createDirectoriesSafe(parent);
                    }
                    tmp = Files.createTempFile(parent, target.getFileName().toString() + "-", ".tmp");
                    try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                        GSON.toJson(json, GSON.newJsonWriter(writer));
                    }
                    try {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } catch (AtomicMoveNotSupportedException ignored) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (Exception ex) {
                    if (tmp != null) {
                        try {
                            Files.deleteIfExists(tmp);
                        } catch (Exception ignored) {
                        }
                    }
                    LOGGER.error("Couldn't save player advancements asynchronously to {}", target, ex);
                }
            });
        ci.cancel();
    }

    @Inject(method = "save()V", at = @At("RETURN"))
    private void prts$clearDirtyAfterSyncSave(CallbackInfo ci) {
        this.prts$dirty = false;
    }
}
