/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntMaps;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/** Guards ServerChainConveyorHandler.hangingPlayers against concurrent mutation/iteration when
 * multiple players mount or ride chain conveyors across parallel player waves. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.chainConveyor.ServerChainConveyorHandler", remap = false)
public abstract class PrtsCreateChainConveyorHandlerMixin {

    @Shadow(remap = false)
    public static Object2IntMap<UUID> hangingPlayers;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$syncHangingPlayersMap(CallbackInfo ci) {
        hangingPlayers = Object2IntMaps.synchronize(new Object2IntOpenHashMap<>());
    }

    @WrapMethod(method = "handleTTLPacket(Lnet/minecraft/world/entity/player/Player;)V", remap = false)
    private static synchronized void prts$syncHandleTtl(Player player, Operation<Void> original) {
        original.call(player);
    }

    @WrapMethod(method = "handleStopRidingPacket(Lnet/minecraft/world/entity/player/Player;)V", remap = false)
    private static synchronized void prts$syncStopRiding(Player player, Operation<Void> original) {
        original.call(player);
    }

    @WrapMethod(method = "tick()V", remap = false)
    private static synchronized void prts$syncTick(Operation<Void> original) {
        original.call();
    }
}
