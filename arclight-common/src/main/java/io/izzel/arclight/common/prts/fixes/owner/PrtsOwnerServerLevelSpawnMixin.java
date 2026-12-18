/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.bridge.core.world.level.WorldBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Intercepts entity spawns initiated inside parallel owner worker bodies so workers never mutate
 * PersistentEntitySectionManager or ChunkMap concurrently. Spawns materialize in deterministic
 * frozen seat order at wave settlement, or hand over synchronously to the parked server thread
 * whenever a Bukkit CreatureSpawnEvent listener may cancel the spawn and affect the return value. */
@Mixin(ServerLevel.class)
public abstract class PrtsOwnerServerLevelSpawnMixin {

    @Inject(method = "addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerAddFreshEntity(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        CreatureSpawnEvent.SpawnReason reason = OwnerWorkerSideEffects.takeSpawnReason();
        if (hasSpawnEventListeners() && OwnerHostEventDispatch.active()) {
            boolean added = Boolean.TRUE.equals(OwnerWorkerSideEffects.runOnHost(() -> {
                if (reason != null) {
                    ((WorldBridge) self).bridge$pushAddEntityReason(reason);
                }
                return self.addFreshEntity(entity);
            }));
            cir.setReturnValue(added);
            return;
        }
        if (OwnerWorkerSideEffects.deferSpawn(self, entity, reason, false)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true)
    private void prts$gateWorkerTryAddFreshEntityWithPassengers(
            Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        CreatureSpawnEvent.SpawnReason reason = OwnerWorkerSideEffects.takeSpawnReason();
        if (hasSpawnEventListeners() && OwnerHostEventDispatch.active()) {
            boolean added = Boolean.TRUE.equals(OwnerWorkerSideEffects.runOnHost(() -> {
                if (reason != null) {
                    ((WorldBridge) self).bridge$pushAddEntityReason(reason);
                }
                return self.tryAddFreshEntityWithPassengers(entity);
            }));
            cir.setReturnValue(added);
            return;
        }
        if (OwnerWorkerSideEffects.deferSpawn(self, entity, reason, true)) {
            cir.setReturnValue(true);
        }
    }

    private static boolean hasSpawnEventListeners() {
        return CreatureSpawnEvent.getHandlerList().getRegisteredListeners().length > 0;
    }
}
