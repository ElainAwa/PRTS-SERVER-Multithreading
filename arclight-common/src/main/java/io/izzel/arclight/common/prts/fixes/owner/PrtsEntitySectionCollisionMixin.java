/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Maintains a lock-free copy-on-write snapshot of hard-collidable entities per EntitySection so
 * collision queries skip non-collidable entities without iterating the full section storage. */
@Mixin(EntitySection.class)
public abstract class PrtsEntitySectionCollisionMixin<T extends EntityAccess>
        implements EntityCollisionIndex.SectionBridge {

    @Unique
    private volatile EntityAccess[] prts$collidables = EntityCollisionIndex.EMPTY;

    @Inject(method = "add(Lnet/minecraft/world/level/entity/EntityAccess;)V", at = @At("RETURN"))
    private void prts$trackCollidableAdd(T entity, CallbackInfo ci) {
        if (entity != null && EntityCollisionIndex.mayBeCollidedWith(entity)) {
            synchronized (this) {
                this.prts$collidables = EntityCollisionIndex.appendEntity(this.prts$collidables, entity);
            }
        }
    }

    @Inject(method = "remove(Lnet/minecraft/world/level/entity/EntityAccess;)Z", at = @At("RETURN"))
    private void prts$trackCollidableRemove(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && entity != null && EntityCollisionIndex.mayBeCollidedWith(entity)) {
            synchronized (this) {
                this.prts$collidables = EntityCollisionIndex.removeEntity(this.prts$collidables, entity);
            }
        }
    }

    @Override
    public EntityAccess[] prts$collidableEntities() {
        return this.prts$collidables;
    }
}
