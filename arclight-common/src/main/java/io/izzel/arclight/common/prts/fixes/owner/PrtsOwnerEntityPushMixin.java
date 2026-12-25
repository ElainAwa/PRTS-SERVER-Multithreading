/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers velocity pushes and entity removals during parallel entity or mod waves so logical
 * removal is immediately visible inside the worker while section unregistration and chunk-map
 * tracker teardown flush deterministically on the host thread. */
@Mixin(value = Entity.class, priority = 400)
public abstract class PrtsOwnerEntityPushMixin {

    @Shadow
    private EntityInLevelCallback levelCallback;

    @Shadow
    private Entity.RemovalReason removalReason;

    @Shadow
    public abstract void setRemoved(Entity.RemovalReason reason);

    @Unique
    private boolean prts$deferredRemovalPending;

    @Inject(method = "push(DDD)V", at = @At("HEAD"), cancellable = true)
    private void prts$deferForeignPush(double dx, double dy, double dz, CallbackInfo ci) {
        if (OwnerWorkerSideEffects.deferPushIfForeign((Entity) (Object) this, dx, dy, dz)) {
            ci.cancel();
        }
    }

    @Inject(method = "unsetRemoved()V", at = @At("HEAD"))
    private void prts$resetDeferredRemovalFlag(CallbackInfo ci) {
        this.prts$deferredRemovalPending = false;
    }

    @Inject(method = "setRemoved(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
        at = @At("HEAD"), cancellable = true, order = 400)
    private void prts$deferForeignRemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        if (this.levelCallback == EntityInLevelCallback.NULL) {
            return;
        }
        Entity self = (Entity) (Object) this;
        boolean inModOrWorldWave = ModWaveScope.active() || TickParallelRuntime.active()
            || BlockEntityParallelRuntime.active();
        boolean inEntityWave = OwnerWorkerSideEffects.active();
        if (!inModOrWorldWave && !inEntityWave) {
            return;
        }
        if (this.prts$deferredRemovalPending) {
            ci.cancel();
            return;
        }
        if (OwnerHostEventDispatch.active() && self.level() instanceof ServerLevel) {
            if (!(self instanceof Player) && !self.isVehicle() && !self.isPassenger()) {
                boolean ownedInWave = (inEntityWave && OwnerWorkerSideEffects.inSameComponent(self))
                    || (ModWaveScope.current() != null && ModWaveScope.current().ownsEntityWrite(self))
                    || TickParallelRuntime.active()
                    || BlockEntityParallelRuntime.active();
                if (ownedInWave) {
                    this.removalReason = reason;
                    this.prts$deferredRemovalPending = true;
                    boolean queued = ModWaveScope.deferOnActiveWorkerScope(() -> {
                        if (this.prts$deferredRemovalPending) {
                            this.prts$deferredRemovalPending = false;
                            this.removalReason = null;
                            if (this.levelCallback != EntityInLevelCallback.NULL) {
                                this.setRemoved(reason);
                            } else {
                                this.removalReason = reason;
                            }
                        }
                    });
                    if (queued) {
                        ci.cancel();
                        return;
                    }
                    this.prts$deferredRemovalPending = false;
                    this.removalReason = null;
                }
            }
            if (inModOrWorldWave || (inEntityWave && OwnerWorkerSideEffects.inSameComponent(self))) {
                OwnerHostEventDispatch.callOnHost(() -> {
                    if (!self.isRemoved()) {
                        this.setRemoved(reason);
                    }
                    return null;
                });
                ci.cancel();
                return;
            }
        }
        if (inEntityWave && !OwnerWorkerSideEffects.inSameComponent(self)) {
            if (OwnerWorkerSideEffects.deferBroadcast(() -> {
                if (!self.isRemoved()) {
                    this.setRemoved(reason);
                }
            })) {
                ci.cancel();
            }
        }
    }
}
