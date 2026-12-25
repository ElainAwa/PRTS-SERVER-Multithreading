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

/** Defers Create AbstractContraptionEntity.disassemble() from parallel workers to deterministic
 * host-thread wave settlement so multi-chunk block placement never aborts mid-disassembly. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.contraptions.AbstractContraptionEntity", remap = false)
public abstract class PrtsCreateContraptionGuardMixin {

    @Shadow(remap = false)
    public abstract void disassemble();

    @Unique
    private boolean prts$deferredDisassemblePending;

    @Inject(method = "disassemble()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$deferWorkerDisassemble(CallbackInfo ci) {
        if (!ModWaveScope.active() && !OwnerWorkerSideEffects.active() && ArclightServer.isPrimaryThread()) {
            return;
        }
        if (ArclightServer.isPrimaryThread()) {
            return;
        }
        if (this.prts$deferredDisassemblePending) {
            ci.cancel();
            return;
        }
        Entity self = (Entity) (Object) this;
        this.prts$deferredDisassemblePending = true;
        boolean queued = ModWaveScope.deferOnActiveWorkerScope(() -> {
            if (this.prts$deferredDisassemblePending) {
                this.prts$deferredDisassemblePending = false;
                if (!self.isRemoved() && self.isAlive()) {
                    this.disassemble();
                }
            }
        });
        if (queued) {
            ci.cancel();
            return;
        }
        this.prts$deferredDisassemblePending = false;
        if (OwnerHostEventDispatch.active()) {
            OwnerHostEventDispatch.callOnHost(() -> {
                if (!self.isRemoved() && self.isAlive()) {
                    this.disassemble();
                }
                return null;
            });
            ci.cancel();
        }
    }
}
