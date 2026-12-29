/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.modsupport.rtsbuilding;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.bridge.core.server.level.ServerPlayerBridge;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.config.PrtsConfigManager;
import io.izzel.arclight.common.prts.support.PrtsModSupportStats;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.File;

/**
 * Narrows {@code RtsPluginDurability.checkpoint(ServerPlayer)} so installing or swapping an RTS
 * plugin persists only the acting player and the shared progression {@link SavedData} entry without
 * flushing every dirty world data file, blocking the server thread on global IO drains, or saving
 * every online player synchronously.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@LoadIfMod(modid = "rtsbuilding", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.rtsbuilding.rtsbuilding.server.plugin.RtsPluginDurability", remap = false)
public abstract class PrtsRtsBuildingPluginDurabilityMixin {

    @Unique
    private static final String PRTS_FEATURE = "narrow-rtsbuilding-plugin-checkpoint";

    @Unique
    private static final String PRTS_SHARED_PROGRESSION_DATA = "rtsbuilding_shared_progression";

    @Redirect(
        method = "checkpoint(Lnet/minecraft/server/level/ServerPlayer;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/DimensionDataStorage;save()V"),
        remap = false, require = 0)
    private static void prts$saveSharedProgressionOnly(DimensionDataStorage storage, ServerPlayer player) {
        if (player == null || !PrtsConfigManager.feature(PrtsConfigManager.MODSUPPORT, PRTS_FEATURE, true)) {
            storage.save();
            return;
        }
        SavedData shared;
        synchronized (storage.cache) {
            shared = storage.cache.get(PRTS_SHARED_PROGRESSION_DATA);
        }
        MinecraftServer server = player.getServer();
        if (shared == null || server == null || server.storageSource == null) {
            storage.save();
            return;
        }
        if (shared.isDirty()) {
            ServerLevel target = server.getLevel(Level.OVERWORLD);
            if (target == null) {
                target = player.serverLevel();
            }
            File dataFile = server.storageSource
                .getDimensionPath(target.dimension())
                .resolve("data")
                .resolve(PRTS_SHARED_PROGRESSION_DATA + ".dat")
                .toFile();
            shared.save(dataFile, target.registryAccess());
        }
        PrtsModSupportStats.count("rtsbuilding-checkpoint-saveddata-narrowed");
    }

    @WrapOperation(
        method = "checkpoint(Lnet/minecraft/server/level/ServerPlayer;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/IOUtilities;waitUntilIOWorkerComplete()V"),
        remap = false, require = 0)
    private static void prts$skipGlobalIoWorkerDrain(Operation<Void> original) {
        if (!PrtsConfigManager.feature(PrtsConfigManager.MODSUPPORT, PRTS_FEATURE, true)) {
            original.call();
            return;
        }
        PrtsModSupportStats.count("rtsbuilding-checkpoint-io-waits-skipped");
    }

    @Redirect(
        method = "checkpoint(Lnet/minecraft/server/level/ServerPlayer;)Z",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/players/PlayerList;saveAll()V"),
        remap = false, require = 0)
    private static void prts$saveSinglePlayerOnly(PlayerList playerList, ServerPlayer player) {
        if (player == null || !PrtsConfigManager.feature(PrtsConfigManager.MODSUPPORT, PRTS_FEATURE, true)) {
            playerList.saveAll();
            return;
        }
        if (player.connection != null && ((ServerPlayerBridge) player).bridge$isPersist()) {
            playerList.playerIo.save(player);
        }
        PrtsModSupportStats.count("rtsbuilding-checkpoint-player-saves-narrowed");
    }
}
