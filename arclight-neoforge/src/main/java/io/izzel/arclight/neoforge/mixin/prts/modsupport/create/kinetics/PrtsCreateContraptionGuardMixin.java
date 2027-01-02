/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Routes off-thread Create AbstractContraptionEntity.disassemble() calls synchronously to the
 * parked host thread and backs collidingEntities with ConcurrentHashMap so parallel contraption
 * collision workers can register colliding entities safely without lock contention. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.AbstractContraptionEntity", remap = false)
public abstract class PrtsCreateContraptionGuardMixin {

    @Shadow(remap = false)
    @Final
    @Mutable
    public Map<Entity, Object> collidingEntities;

    @Shadow(remap = false)
    public abstract void disassemble();

    @Unique
    private int prts$deferredDisassembleTick = Integer.MIN_VALUE;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentCollidingEntities(CallbackInfo ci) {
        if (!(this.collidingEntities instanceof ConcurrentHashMap)) {
            this.collidingEntities = PrtsModConcurrency.newNullSafeConcurrentMap(this.collidingEntities);
        }
    }

    @Inject(method = "disassemble()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$deferWorkerDisassemble(CallbackInfo ci) {
        boolean contraptionWorker = PrtsModConcurrency.ContraptionSweptHelper.isWorkerApplyActive();
        if (!contraptionWorker && !ModWaveScope.active() && !OwnerWorkerSideEffects.active()
                && ArclightServer.isPrimaryThread()) {
            return;
        }
        if (!contraptionWorker && ArclightServer.isPrimaryThread()) {
            return;
        }
        Entity self = (Entity) (Object) this;
        if (contraptionWorker) {
            int nowTick = self.tickCount;
            if (this.prts$deferredDisassembleTick == nowTick) {
                ci.cancel();
                return;
            }
            this.prts$deferredDisassembleTick = nowTick;
            if (PrtsModConcurrency.ContraptionSweptHelper.deferWorkerPostAction(() -> {
                this.prts$deferredDisassembleTick = Integer.MIN_VALUE;
                if (!self.isRemoved() && self.isAlive()) {
                    this.disassemble();
                }
            })) {
                ci.cancel();
                return;
            }
            this.prts$deferredDisassembleTick = Integer.MIN_VALUE;
        }
        ModWaveScope modScope = ModWaveScope.current();
        if (modScope != null && modScope.isSectionScoped()) {
            throw modScope.failClosedSectionEscape(self.blockPosition());
        }
        if (OwnerHostEventDispatch.active()) {
            OwnerHostEventDispatch.callOnHost(() -> {
                if (!self.isRemoved() && self.isAlive()) {
                    this.disassemble();
                }
                return null;
            });
            ci.cancel();
            return;
        }
        int nowTick = self.tickCount;
        if (this.prts$deferredDisassembleTick == nowTick) {
            ci.cancel();
            return;
        }
        this.prts$deferredDisassembleTick = nowTick;
        boolean queued = ModWaveScope.deferOnActiveWorkerScope(() -> {
            this.prts$deferredDisassembleTick = Integer.MIN_VALUE;
            if (!self.isRemoved() && self.isAlive()) {
                this.disassemble();
            }
        });
        if (queued) {
            ci.cancel();
            return;
        }
        this.prts$deferredDisassembleTick = Integer.MIN_VALUE;
    }
}
