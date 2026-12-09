/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/** Fast tracking-range and out-of-range checks for ChunkMap.TrackedEntity when parallel engines
 * are active, preserving exact vanilla pairing and unpairing semantics. */
@Mixin(ChunkMap.TrackedEntity.class)
public abstract class PrtsTrackedEntityFastMixin implements SpatialTrackerGrid.TrackedEntityBridge {

    @Shadow
    @Final
    Entity entity;

    @Shadow
    @Final
    net.minecraft.server.level.ServerEntity serverEntity;

    @Shadow
    net.minecraft.core.SectionPos lastSectionPos;

    @Override
    public Entity prts$entity() {
        return this.entity;
    }

    @Override
    public net.minecraft.core.SectionPos prts$lastSectionPos() {
        return this.lastSectionPos;
    }

    @Override
    public void prts$setLastSectionPos(net.minecraft.core.SectionPos pos) {
        this.lastSectionPos = pos;
    }

    @Override
    public net.minecraft.server.level.ServerEntity prts$serverEntity() {
        return this.serverEntity;
    }

    @Override
    public Set<ServerPlayerConnection> prts$seenBy() {
        return this.seenBy;
    }

    @Shadow
    @Final
    public Set<ServerPlayerConnection> seenBy;

    @Shadow
    private int range;

    @Shadow
    private int scaledRange(int range) {
        throw new AssertionError();
    }

    // Bypass getIndirectPassengers stream allocation at HEAD when !isVehicle() (exact scaledRange).
    @Inject(method = "getEffectiveRange()I", at = @At("HEAD"), cancellable = true)
    private void prts$fastEffectiveRange(CallbackInfoReturnable<Integer> cir) {
        if (KernelSettings.entityOrChunkParallelFast() && !this.entity.isVehicle()) {
            cir.setReturnValue(this.scaledRange(this.range));
        }
    }

    // Cancel HEAD updatePlayer for out-of-range unseen non-vehicles; tracked/vehicle/in-range pairs fall through.
    @Inject(method = "updatePlayer(Lnet/minecraft/server/level/ServerPlayer;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$fastUpdatePlayer(ServerPlayer player, CallbackInfo ci) {
        if (!KernelSettings.entityOrChunkParallelFast()) {
            return;
        }
        if (player == this.entity) {
            ci.cancel();
            return;
        }
        if (!this.entity.isVehicle()) {
            double dx = player.getX() - this.entity.getX();
            double dz = player.getZ() - this.entity.getZ();
            double maxRange = this.scaledRange(this.range);
            if (dx * dx + dz * dz > maxRange * maxRange
                && (this.seenBy.isEmpty() || !this.seenBy.contains(player.connection))) {
                ci.cancel();
            }
        }
    }
}
