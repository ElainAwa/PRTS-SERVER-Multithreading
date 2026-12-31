/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.util.Optional;
import java.util.UUID;

/**
 * Offloads player NBT gzip compression and atomic temp-file replacement during incremental
 * autosave onto the chunk IO pool, serialized per player UUID and drained before sync saves/loads.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PlayerDataStorage.class)
public abstract class PrtsPlayerDataStorageAsyncMixin {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private File playerDir;

    @Inject(method = "save(Lnet/minecraft/world/entity/player/Player;)V", at = @At("HEAD"))
    private void prts$drainBeforeSyncPlayerSave(Player player, CallbackInfo ci) {
        if (player != null && SaveParallelRuntime.activeAsyncPlayerSaveUuid() == null) {
            SaveParallelRuntime.awaitPlayerIo(player.getUUID());
        }
    }

    @Inject(method = "load(Lnet/minecraft/world/entity/player/Player;)Ljava/util/Optional;",
        at = @At("HEAD"))
    private void prts$drainBeforePlayerLoadRoot(Player player,
                                                CallbackInfoReturnable<Optional<CompoundTag>> cir) {
        if (player != null) {
            SaveParallelRuntime.awaitPlayerIo(player.getUUID());
        }
    }

    @Inject(method = "load(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;)Ljava/util/Optional;",
        at = @At("HEAD"))
    private void prts$drainBeforePlayerLoad(Player player, String suffix,
                                            CallbackInfoReturnable<Optional<CompoundTag>> cir) {
        if (player != null) {
            SaveParallelRuntime.awaitPlayerIo(player.getUUID());
        }
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/entity/player/Player;)V",
        at = @At(value = "INVOKE",
            target = "Ljava/nio/file/Files;createTempFile(Ljava/nio/file/Path;Ljava/lang/String;Ljava/lang/String;[Ljava/nio/file/attribute/FileAttribute;)Ljava/nio/file/Path;"))
    private Path prts$deferTempFileCreate(Path dir, String prefix, String suffix, FileAttribute<?>[] attrs,
                                          Operation<Path> original) throws IOException {
        if (SaveParallelRuntime.activeAsyncPlayerSaveUuid() != null) {
            return null;
        }
        return original.call(dir, prefix, suffix, attrs);
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/entity/player/Player;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/nbt/NbtIo;writeCompressed(Lnet/minecraft/nbt/CompoundTag;Ljava/nio/file/Path;)V"))
    private void prts$captureTagForAsyncWrite(CompoundTag tag, Path tempFile,
                                              Operation<Void> original,
                                              @Share("prts$asyncPlayerTag") LocalRef<CompoundTag> capturedTag) {
        if (SaveParallelRuntime.activeAsyncPlayerSaveUuid() != null) {
            capturedTag.set(tag);
            return;
        }
        original.call(tag, tempFile);
    }

    @WrapOperation(method = "save(Lnet/minecraft/world/entity/player/Player;)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/Util;safeReplaceFile(Ljava/nio/file/Path;Ljava/nio/file/Path;Ljava/nio/file/Path;)V"))
    private void prts$submitAsyncPlayerWrite(Path currentFile, Path tempFile, Path backupFile,
                                             Operation<Void> original,
                                             @Share("prts$asyncPlayerTag") LocalRef<CompoundTag> capturedTag) {
        UUID asyncUuid = SaveParallelRuntime.activeAsyncPlayerSaveUuid();
        CompoundTag tag = capturedTag.get();
        if (asyncUuid == null || tag == null) {
            original.call(currentFile, tempFile, backupFile);
            return;
        }
        Path dir = this.playerDir.toPath();
        String uuidStr = asyncUuid.toString();
        ChunkColdExecutor ioExec = KernelModule.instance().chunkIoExecutor();
        SaveParallelRuntime.submitPlayerIo(asyncUuid,
            task -> ioExec.submit(ChunkColdExecutor.Priority.BACKGROUND, task),
            () -> {
                try {
                    Path tmp = Files.createTempFile(dir, uuidStr + "-", ".dat");
                    NbtIo.writeCompressed(tag, tmp);
                    Util.safeReplaceFile(currentFile, tmp, backupFile);
                } catch (Exception ex) {
                    LOGGER.warn("Failed to save player data asynchronously for {}", uuidStr, ex);
                }
            });
    }
}
