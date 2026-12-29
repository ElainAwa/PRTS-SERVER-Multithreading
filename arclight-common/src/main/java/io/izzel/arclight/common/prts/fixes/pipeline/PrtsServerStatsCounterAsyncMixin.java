/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.KernelModule;
import io.izzel.arclight.common.prts.kernel.domain.chunk.ChunkColdExecutor;
import io.izzel.arclight.common.prts.kernel.domain.chunk.save.SaveParallelRuntime;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Offloads dirty {@link ServerStatsCounter} JSON file writes during incremental autosave onto the
 * chunk IO pool per player UUID and skips writes when no stats changed.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(ServerStatsCounter.class)
public abstract class PrtsServerStatsCounterAsyncMixin {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Shadow
    @Final
    private File file;

    @Shadow
    protected abstract String toJson();

    @Unique
    private boolean prts$dirty = true;

    @Inject(method = "setValue(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/stats/Stat;I)V",
        at = @At("RETURN"))
    private void prts$markStatsDirty(Player player, Stat<?> stat, int value, CallbackInfo ci) {
        this.prts$dirty = true;
    }

    @Inject(method = "save()V", at = @At("HEAD"), cancellable = true)
    private void prts$offloadIncrementalStatsSave(CallbackInfo ci) {
        UUID asyncUuid = SaveParallelRuntime.activeAsyncPlayerSaveUuid();
        if (asyncUuid == null) {
            return;
        }
        if (!this.prts$dirty) {
            ci.cancel();
            return;
        }
        String serialized = this.toJson();
        this.prts$dirty = false;
        Path target = this.file.toPath();
        ChunkColdExecutor ioExec = KernelModule.instance().chunkIoExecutor();
        SaveParallelRuntime.submitPlayerIo(asyncUuid,
            task -> ioExec.submit(ChunkColdExecutor.Priority.BACKGROUND, task),
            () -> {
                Path tmp = null;
                try {
                    Path parent = target.toAbsolutePath().getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    tmp = Files.createTempFile(parent, target.getFileName().toString() + "-", ".tmp");
                    Files.writeString(tmp, serialized, StandardCharsets.UTF_8);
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
                    LOGGER.error("Couldn't save stats asynchronously to {}", target, ex);
                }
            });
        ci.cancel();
    }

    @Inject(method = "save()V", at = @At("RETURN"))
    private void prts$clearDirtyAfterSyncSave(CallbackInfo ci) {
        this.prts$dirty = false;
    }
}
