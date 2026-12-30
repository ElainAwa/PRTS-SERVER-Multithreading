/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;

/**
 * Validates RopeRidingPacket before Simulated resets the player's floating counters and fall
 * distance, closing the arbitrary client-side fly and fall-damage immunity exploit.
 */
@LoadIfMod(modid = "simulated", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.simulated_team.simulated.network.packets.RopeRidingPacket", remap = false)
public abstract class PrtsSimulatedRopePacketGuardMixin {

    @Shadow(remap = false)
    @Final
    private UUID uuid;

    @Shadow(remap = false)
    @Final
    private boolean stop;

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static MethodHandle prts$contextPlayer;
    @Unique
    private static MethodHandle prts$getRopeManager;
    @Unique
    private static MethodHandle prts$getStrand;
    @Unique
    private static Field prts$hangingPlayersField;

    @Unique
    private static void prts$resolveHandles(ClassLoader cl) {
        if (prts$handlesResolved) {
            return;
        }
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            Class<?> ctxClass = Class.forName("foundry.veil.api.network.handler.ServerPacketContext", false, cl);
            prts$contextPlayer = lookup.findVirtual(ctxClass, "player", MethodType.methodType(ServerPlayer.class));

            Class<?> mgrClass = Class.forName(
                "dev.simulated_team.simulated.content.blocks.rope.strand.server.ServerLevelRopeManager", false, cl);
            Class<?> strandClass = Class.forName(
                "dev.simulated_team.simulated.content.blocks.rope.strand.server.ServerRopeStrand", false, cl);
            prts$getRopeManager = lookup.findStatic(mgrClass, "getOrCreate", MethodType.methodType(mgrClass, Level.class));
            prts$getStrand = lookup.findVirtual(mgrClass, "getStrand", MethodType.methodType(strandClass, UUID.class));

            Class<?> handlerClass = Class.forName(
                "com.simibubi.create.content.kinetics.chainConveyor.ServerChainConveyorHandler", false, cl);
            prts$hangingPlayersField = handlerClass.getField("hangingPlayers");
        } catch (Throwable ignored) {
            prts$contextPlayer = null;
        }
        prts$handlesResolved = true;
    }

    @WrapMethod(method = "handle", remap = false)
    private void prts$validateRopeRidingPacket(@Coerce Object context, Operation<Void> original) {
        if (context == null) {
            return;
        }
        prts$resolveHandles(context.getClass().getClassLoader());
        if (prts$contextPlayer == null) {
            original.call(context);
            return;
        }
        try {
            ServerPlayer player = (ServerPlayer) prts$contextPlayer.invoke(context);
            if (player == null || !player.isAlive()) {
                return;
            }
            if (this.stop) {
                Map<?, ?> hanging = prts$hangingPlayersField != null
                    ? (Map<?, ?>) prts$hangingPlayersField.get(null) : null;
                if (hanging != null && !hanging.containsKey(player.getUUID())) {
                    return;
                }
            } else {
                if (this.uuid == null || prts$getRopeManager == null || prts$getStrand == null) {
                    return;
                }
                ServerLevel level = player.serverLevel();
                Object manager = prts$getRopeManager.invoke(level);
                if (manager == null || prts$getStrand.invoke(manager, this.uuid) == null) {
                    return;
                }
            }
        } catch (Throwable ignored) {
            return;
        }
        original.call(context);
    }
}
