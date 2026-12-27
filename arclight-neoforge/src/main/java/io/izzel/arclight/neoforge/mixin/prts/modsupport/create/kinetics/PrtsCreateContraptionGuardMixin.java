/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.mod.server.ArclightServer;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerWorkerSideEffects;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Routes off-thread Create AbstractContraptionEntity.disassemble() calls synchronously to the
 * parked host thread when available (falling back to tick-stamped wave deferral) so block placement
 * completes before callers clear controller state and never wedges after a wave rollback. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.AbstractContraptionEntity", remap = false)
public abstract class PrtsCreateContraptionGuardMixin {

    @Shadow(remap = false)
    public abstract void disassemble();

    @Unique
    private int prts$deferredDisassembleTick = Integer.MIN_VALUE;

    @Inject(method = "disassemble()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$deferWorkerDisassemble(CallbackInfo ci) {
        if (!ModWaveScope.active() && !OwnerWorkerSideEffects.active() && ArclightServer.isPrimaryThread()) {
            return;
        }
        if (ArclightServer.isPrimaryThread()) {
            return;
        }
        Entity self = (Entity) (Object) this;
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
