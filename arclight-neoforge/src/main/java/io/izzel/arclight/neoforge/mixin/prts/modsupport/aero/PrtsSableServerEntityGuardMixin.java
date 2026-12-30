/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Guards ServerEntity.sendChanges so an exception thrown while Sable has temporarily transformed
 * the entity into plot space cannot leave the entity stranded at plot coordinates (~20.48M).
 */
@LoadIfMod(modid = "sable", condition = LoadIfMod.ModCondition.PRESENT)
@Mixin(value = ServerEntity.class, priority = 1500)
public abstract class PrtsSableServerEntityGuardMixin {

    @Shadow
    @Final
    private Entity entity;

    @WrapMethod(method = "sendChanges()V")
    private void prts$restorePosOnSendChangesException(Operation<Void> original) {
        Vec3 saved = this.entity.position();
        try {
            original.call();
        } catch (Throwable t) {
            if (saved != null && this.entity.position() != saved) {
                this.entity.setPosRaw(saved.x, saved.y, saved.z);
            }
            throw t;
        }
    }
}
