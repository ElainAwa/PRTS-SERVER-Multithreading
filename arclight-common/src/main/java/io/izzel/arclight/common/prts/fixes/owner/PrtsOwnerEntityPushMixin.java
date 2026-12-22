/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.be.BlockEntityParallelRuntime;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defers velocity pushes and routes entity removals during parallel entity or mod waves so
 * section unregistration and chunk-map tracker teardown always run on the host thread. */
@Mixin(Entity.class)
public abstract class PrtsOwnerEntityPushMixin {

    @Shadow
    private EntityInLevelCallback levelCallback;

    @Shadow
    public abstract void setRemoved(Entity.RemovalReason reason);

    @Inject(method = "push(DDD)V", at = @At("HEAD"), cancellable = true)
    private void prts$deferForeignPush(double dx, double dy, double dz, CallbackInfo ci) {
        if (OwnerWorkerSideEffects.deferPushIfForeign((Entity) (Object) this, dx, dy, dz)) {
            ci.cancel();
        }
    }

    @Inject(method = "setRemoved(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
        at = @At("HEAD"), cancellable = true)
    private void prts$deferForeignRemoval(Entity.RemovalReason reason, CallbackInfo ci) {
        if (this.levelCallback == EntityInLevelCallback.NULL) {
            return;
        }
        Entity self = (Entity) (Object) this;
        if ((ModWaveScope.active() || TickParallelRuntime.active() || BlockEntityParallelRuntime.active())
                && OwnerHostEventDispatch.active() && self.level() instanceof ServerLevel) {
            OwnerHostEventDispatch.callOnHost(() -> {
                if (!self.isRemoved()) {
                    this.setRemoved(reason);
                }
                return null;
            });
            ci.cancel();
            return;
        }
        if (!OwnerWorkerSideEffects.active()) {
            return;
        }
        if (OwnerWorkerSideEffects.inSameComponent(self)) {
            if (OwnerHostEventDispatch.active() && self.level() instanceof ServerLevel) {
                OwnerHostEventDispatch.callOnHost(() -> {
                    if (!self.isRemoved()) {
                        this.setRemoved(reason);
                    }
                    return null;
                });
                ci.cancel();
            }
            return;
        }
        if (OwnerWorkerSideEffects.deferBroadcast(() -> {
            if (!self.isRemoved()) {
                this.setRemoved(reason);
            }
        })) {
            ci.cancel();
        }
    }
}
