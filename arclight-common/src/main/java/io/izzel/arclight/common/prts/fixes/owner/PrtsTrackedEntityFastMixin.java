/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.SpatialTrackerGrid;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

/** Exposes TrackedEntity internals and removes indirect-passenger Stream allocation in
 * {@link ChunkMap.TrackedEntity#getEffectiveRange()} without per-call CallbackInfo overhead. */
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

    /** @author PRTS @reason Bypass getIndirectPassengers stream allocation when not a vehicle without CallbackInfoReturnable. */
    @Overwrite
    private int getEffectiveRange() {
        int effective = this.range;
        if (this.entity.isVehicle()) {
            for (Entity passenger : this.entity.getIndirectPassengers()) {
                int passengerRange = passenger.getType().clientTrackingRange() * 16;
                if (passengerRange > effective) {
                    effective = passengerRange;
                }
            }
        }
        return this.scaledRange(effective);
    }
}
