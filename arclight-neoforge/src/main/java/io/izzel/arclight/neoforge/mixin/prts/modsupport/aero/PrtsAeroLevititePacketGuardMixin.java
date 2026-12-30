/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsSableBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Enforces a SubLevel-aware 16-block reach check on LevititeCatalystCrystallizationPacket so a
 * forged client packet cannot crystallize arbitrary distant loaded chunks.
 */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.network.packets.LevititeCatalystCrystallizationPacket", remap = false)
public abstract class PrtsAeroLevititePacketGuardMixin {

    @Unique
    private static final double PRTS_MAX_REACH_SQR = 16.0D * 16.0D;

    @Shadow(remap = false)
    @Final
    private BlockPos pos;

    @Unique
    private static volatile MethodHandle prts$contextPlayer;
    @Unique
    private static volatile boolean prts$resolved;

    @Unique
    private static ServerPlayer prts$extractPlayer(Object context) {
        if (!prts$resolved) {
            try {
                Class<?> ctxClass = Class.forName(
                    "foundry.veil.api.network.handler.ServerPacketContext", false, context.getClass().getClassLoader());
                prts$contextPlayer = MethodHandles.publicLookup()
                    .findVirtual(ctxClass, "player", MethodType.methodType(ServerPlayer.class));
            } catch (Throwable ignored) {
                prts$contextPlayer = null;
            }
            prts$resolved = true;
        }
        if (prts$contextPlayer == null) {
            return null;
        }
        try {
            return (ServerPlayer) prts$contextPlayer.invoke(context);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @WrapMethod(method = "handle", remap = false)
    private void prts$validateCrystallizationReach(@Coerce Object context, Operation<Void> original) {
        if (context == null || this.pos == null) {
            return;
        }
        ServerPlayer player = prts$extractPlayer(context);
        if (player == null || !player.isAlive()) {
            return;
        }
        double distSq = PrtsSableBridge.distanceSquaredWithSubLevels(
            player.serverLevel(), player.position(),
            this.pos.getX() + 0.5D, this.pos.getY() + 0.5D, this.pos.getZ() + 0.5D);
        if (distSq > PRTS_MAX_REACH_SQR) {
            return;
        }
        original.call(context);
    }
}
