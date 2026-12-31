/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.domain.modcompat.ModWaveScope;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Defers Create advancement awards triggered during EncasedFan rebuilds off worker threads. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity", remap = false)
public abstract class PrtsCreateEncasedFanWorkerMixin {

    @WrapOperation(
        method = "tick()V",
        at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/fan/EncasedFanBlockEntity;award(Lcom/simibubi/create/foundation/advancement/CreateAdvancement;)V"),
        remap = false)
    private void prts$deferAwardOnWorker(@Coerce Object self, @Coerce Object advancement, Operation<Void> original) {
        if (!ModWaveScope.active()) {
            original.call(self, advancement);
            return;
        }
        BlockEntity be = (BlockEntity) (Object) this;
        if (!ModWaveScope.deferOnActiveWorkerScope(() -> {
            if (!be.isRemoved() && be.hasLevel()) {
                original.call(self, advancement);
            }
        })) {
            original.call(self, advancement);
        }
    }
}
