/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.net;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import io.izzel.arclight.common.prts.kernel.domain.entity.publish.NetworkPublishRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.publish.PublishedSnapshot;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Publishes committed entity snapshots into NetworkPublishRuntime at ServerEntity broadcast points
 * when position or rotation changed, and evicts removed entity snapshots on pairing teardown.
 * Priority 1500 ensures sendChanges RETURN runs after sub-level transforms restore world coordinates. */
@Mixin(value = ServerEntity.class, priority = 1500)
public abstract class PrtsServerEntityPublishMixin implements SpatialTrackerGrid.ServerEntityPassengerBridge {

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private Entity entity;

    @Shadow
    private java.util.List<Entity> lastPassengers;

    @Override
    public boolean prts$hasLastPassengers() {
        return this.lastPassengers != null && !this.lastPassengers.isEmpty();
    }

    @Unique
    private int prts$viewerCount;

    @Unique
    private boolean prts$publishedOnce;

    @Unique
    private double prts$pubX;

    @Unique
    private double prts$pubY;

    @Unique
    private double prts$pubZ;

    @Unique
    private float prts$pubYaw;

    @Unique
    private float prts$pubPitch;

    @Inject(method = "sendChanges()V", at = @At("RETURN"))
    private void prts$publishCommittedEntityState(CallbackInfo ci) {
        if (!NetworkPublishRuntime.hasActiveSubscribers() || this.prts$viewerCount <= 0) {
            return;
        }
        double x = this.entity.getX();
        double y = this.entity.getY();
        double z = this.entity.getZ();
        float yaw = this.entity.getYRot();
        float pitch = this.entity.getXRot();
        if (this.prts$publishedOnce
            && x == this.prts$pubX && y == this.prts$pubY && z == this.prts$pubZ
            && yaw == this.prts$pubYaw && pitch == this.prts$pubPitch) {
            return;
        }
        this.prts$publishedOnce = true;
        this.prts$pubX = x;
        this.prts$pubY = y;
        this.prts$pubZ = z;
        this.prts$pubYaw = yaw;
        this.prts$pubPitch = pitch;
        NetworkPublishRuntime.publishEntity(this.level, this.entity);
    }

    @Inject(method = "removePairing(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"))
    private void prts$notePairingRemoval(ServerPlayer player, CallbackInfo ci) {
        if (this.prts$viewerCount > 0) {
            this.prts$viewerCount--;
        }
        if (this.entity.isRemoved()) {
            NetworkPublishRuntime.invalidateSession(this.level, this.entity);
            NetworkPublishRuntime.evictRemovedEntity(this.level, this.entity);
        }
    }

    @Inject(method = "addPairing(Lnet/minecraft/server/level/ServerPlayer;)V", at = @At("RETURN"))
    private void prts$offerPairingRevision(ServerPlayer player, CallbackInfo ci) {
        this.prts$viewerCount++;
        if (!NetworkPublishRuntime.hasActiveSubscribers()) {
            return;
        }
        PublishedSnapshot snap = NetworkPublishRuntime.publishEntity(this.level, this.entity);
        if (snap != null && player != null) {
            NetworkPublishRuntime.offerToConnection(player.getStringUUID(), snap.revision());
        }
    }
}
