/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Restores vanilla moved-wrongly anti-cheat validation when Sable's redirect suppresses
 * ServerPlayerGameMode.isCreative() server-wide, keeping the exemption scoped strictly to players
 * who are tracking or adjacent to a SubLevel.
 */
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1500)
public abstract class PrtsSableAntiCheatRestoreMixin {

    @Shadow
    @Final
    static Logger LOGGER;

    @Shadow
    public ServerPlayer player;

    @Inject(
        method = "handleMovePlayer(Lnet/minecraft/network/protocol/game/ServerboundMovePlayerPacket;)V",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/server/level/ServerPlayer;noPhysics:Z",
            opcode = Opcodes.GETFIELD,
            ordinal = 0
        )
    )
    private void prts$restoreMovedWronglyOutsideSubLevel(CallbackInfo ci,
                                                         @Local(name = "d11") double d11,
                                                         @Local(name = "flag1") LocalBooleanRef flag1) {
        if (flag1.get() || this.player == null) {
            return;
        }
        double threshold = Math.max(0.0625D, org.spigotmc.SpigotConfig.movedWronglyThreshold);
        if (!this.player.isChangingDimension()
            && d11 > threshold
            && !this.player.isSleeping()
            && !this.player.gameMode.isCreative()
            && this.player.gameMode.getGameModeForPlayer() != GameType.SPECTATOR
            && !PrtsSableBridge.isNearOrTrackingSubLevel(this.player)) {
            flag1.set(true);
            LOGGER.warn("{} moved wrongly!", this.player.getName().getString());
        }
    }
}
