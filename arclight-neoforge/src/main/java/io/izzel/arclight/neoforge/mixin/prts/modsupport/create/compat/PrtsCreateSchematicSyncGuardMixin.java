/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.compat;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Immediately marks player inventory dirty and broadcasts container changes after SchematicSyncPacket
 * updates item components so fast slot switches receive synchronized schematic settings. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.schematics.packet.SchematicSyncPacket", remap = false)
public abstract class PrtsCreateSchematicSyncGuardMixin {

    @Inject(method = "handle(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"), remap = false)
    private void prts$flushSchematicComponentChanges(ServerPlayer player, CallbackInfo ci) {
        if (player != null) {
            player.getInventory().setChanged();
            if (player.containerMenu != null) {
                player.containerMenu.broadcastChanges();
            }
        }
    }
}
