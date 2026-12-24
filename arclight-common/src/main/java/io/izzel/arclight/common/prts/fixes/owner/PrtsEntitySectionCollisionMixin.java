/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Maintains a lock-free copy-on-write snapshot of hard-collidable entities and an O(1) ItemEntity
 * counter per EntitySection so collision and hopper/funnel item queries skip empty sections. */
@Mixin(EntitySection.class)
public abstract class PrtsEntitySectionCollisionMixin<T extends EntityAccess>
        implements EntityCollisionIndex.SectionBridge {

    @Unique
    private volatile EntityAccess[] prts$collidables = EntityCollisionIndex.EMPTY;

    @Unique
    private volatile int prts$itemCount;

    @Inject(method = "add(Lnet/minecraft/world/level/entity/EntityAccess;)V", at = @At("RETURN"))
    private void prts$trackCollidableAdd(T entity, CallbackInfo ci) {
        if (entity == null) {
            return;
        }
        boolean item = entity instanceof ItemEntity;
        boolean collidable = EntityCollisionIndex.mayBeCollidedWith(entity);
        if (item || collidable) {
            synchronized (this) {
                if (item) {
                    this.prts$itemCount++;
                }
                if (collidable) {
                    this.prts$collidables = EntityCollisionIndex.appendEntity(this.prts$collidables, entity);
                }
            }
        }
    }

    @Inject(method = "remove(Lnet/minecraft/world/level/entity/EntityAccess;)Z", at = @At("RETURN"))
    private void prts$trackCollidableRemove(T entity, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() || entity == null) {
            return;
        }
        boolean item = entity instanceof ItemEntity;
        boolean collidable = EntityCollisionIndex.mayBeCollidedWith(entity);
        if (item || collidable) {
            synchronized (this) {
                if (item && this.prts$itemCount > 0) {
                    this.prts$itemCount--;
                }
                if (collidable) {
                    this.prts$collidables = EntityCollisionIndex.removeEntity(this.prts$collidables, entity);
                }
            }
        }
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;"
        + "Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)"
        + "Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
        at = @At("HEAD"), cancellable = true)
    private <U extends T> void prts$skipEmptyItemSection(
            EntityTypeTest<T, U> filter, AABB box,
            AbortableIterationConsumer<? super U> consumer,
            CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir) {
        if (this.prts$itemCount == 0 && filter.getBaseClass() == ItemEntity.class) {
            cir.setReturnValue(AbortableIterationConsumer.Continuation.CONTINUE);
        }
    }

    @Override
    public EntityAccess[] prts$collidableEntities() {
        return this.prts$collidables;
    }

    @Override
    public int prts$itemEntityCount() {
        return this.prts$itemCount;
    }
}
