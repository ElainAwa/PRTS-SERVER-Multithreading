/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.entity.publish.NetworkPublishRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.publish.PublishedSnapshot;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Publishes committed entity snapshots into NetworkPublishRuntime at ServerEntity broadcast points
 * and invalidates player publish sessions on pairing teardown so stale generations never leak. */
@Mixin(ServerEntity.class)
public abstract class PrtsServerEntityPublishMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private Entity entity;

    @Inject(method = "sendChanges()V", at = @At("RETURN"))
    private void prts$publishCommittedEntityState(CallbackInfo ci) {
        NetworkPublishRuntime.publishEntity(this.level, this.entity);
    }

    @Inject(method = "removePairing(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"))
    private void prts$notePairingRemoval(ServerPlayer player, CallbackInfo ci) {
        if (this.entity.isRemoved()) {
            NetworkPublishRuntime.invalidateSession(this.level, this.entity);
        }
    }

    @Inject(method = "addPairing(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"))
    private void prts$offerPairingRevision(ServerPlayer player, CallbackInfo ci) {
        PublishedSnapshot snap = NetworkPublishRuntime.publishEntity(this.level, this.entity);
        if (snap != null && player != null) {
            NetworkPublishRuntime.offerToConnection(player.getStringUUID(), snap.revision());
        }
    }
}
