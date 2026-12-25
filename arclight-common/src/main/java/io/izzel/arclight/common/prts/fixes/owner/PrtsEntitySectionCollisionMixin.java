/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Arrays;
import java.util.stream.Stream;

/** Maintains lock-free copy-on-write entity, collidable, and ItemEntity snapshots per EntitySection
 * so concurrent cross-section moves stay immediately visible without iterator corruption. */
@Mixin(EntitySection.class)
public abstract class PrtsEntitySectionCollisionMixin<T extends EntityAccess>
        implements EntityCollisionIndex.SectionBridge {

    @Shadow
    @Final
    private ClassInstanceMultiMap<T> storage;

    @Unique
    private volatile EntityAccess[] prts$allEntities = EntityCollisionIndex.EMPTY;

    @Unique
    private volatile EntityAccess[] prts$collidables = EntityCollisionIndex.EMPTY;

    @Unique
    private volatile int prts$itemCount;

    /** @author PRTS @reason Synchronize section mutations and publish immutable COW snapshots. */
    @Overwrite
    public void add(T entity) {
        if (entity == null) {
            return;
        }
        boolean item = entity instanceof ItemEntity;
        boolean collidable = EntityCollisionIndex.mayBeCollidedWith(entity);
        synchronized (this) {
            this.storage.add(entity);
            this.prts$allEntities = EntityCollisionIndex.appendEntity(this.prts$allEntities, entity);
            if (item) {
                this.prts$itemCount++;
            }
            if (collidable) {
                this.prts$collidables = EntityCollisionIndex.appendEntity(this.prts$collidables, entity);
            }
        }
    }

    /** @author PRTS @reason Synchronize section removals and update immutable COW snapshots. */
    @Overwrite
    public boolean remove(T entity) {
        if (entity == null) {
            return false;
        }
        boolean item = entity instanceof ItemEntity;
        boolean collidable = EntityCollisionIndex.mayBeCollidedWith(entity);
        synchronized (this) {
            boolean removed = this.storage.remove(entity);
            if (!removed) {
                return false;
            }
            this.prts$allEntities = EntityCollisionIndex.removeEntity(this.prts$allEntities, entity);
            if (item && this.prts$itemCount > 0) {
                this.prts$itemCount--;
            }
            if (collidable) {
                this.prts$collidables = EntityCollisionIndex.removeEntity(this.prts$collidables, entity);
            }
            return true;
        }
    }

    /** @author PRTS @reason Lock-free COW snapshot scan for bounding-box entity queries. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public AbortableIterationConsumer.Continuation getEntities(
            AABB box, AbortableIterationConsumer<T> consumer) {
        EntityAccess[] snap = this.prts$allEntities;
        for (int i = 0; i < snap.length; i++) {
            EntityAccess entity = snap[i];
            if (entity.getBoundingBox().intersects(box)
                && consumer.accept((T) entity).shouldAbort()) {
                return AbortableIterationConsumer.Continuation.ABORT;
            }
        }
        return AbortableIterationConsumer.Continuation.CONTINUE;
    }

    /** @author PRTS @reason Lock-free COW snapshot scan with O(1) empty ItemEntity short-circuit. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public <U extends T> AbortableIterationConsumer.Continuation getEntities(
            EntityTypeTest<T, U> filter, AABB box,
            AbortableIterationConsumer<? super U> consumer) {
        if (this.prts$itemCount == 0 && filter.getBaseClass() == ItemEntity.class) {
            return AbortableIterationConsumer.Continuation.CONTINUE;
        }
        EntityAccess[] snap = this.prts$allEntities;
        if (snap.length == 0) {
            return AbortableIterationConsumer.Continuation.CONTINUE;
        }
        for (int i = 0; i < snap.length; i++) {
            EntityAccess entity = snap[i];
            U cast = filter.tryCast((T) entity);
            if (cast != null && entity.getBoundingBox().intersects(box)
                && consumer.accept(cast).shouldAbort()) {
                return AbortableIterationConsumer.Continuation.ABORT;
            }
        }
        return AbortableIterationConsumer.Continuation.CONTINUE;
    }

    /** @author PRTS @reason Lock-free empty check from published COW snapshot. */
    @Overwrite
    public boolean isEmpty() {
        return this.prts$allEntities.length == 0;
    }

    /** @author PRTS @reason Lock-free stream view over published COW snapshot. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public Stream<T> getEntities() {
        EntityAccess[] snap = this.prts$allEntities;
        return snap.length == 0 ? Stream.empty() : (Stream<T>) Arrays.stream(snap);
    }

    /** @author PRTS @reason Lock-free size from published COW snapshot. */
    @Overwrite
    public int size() {
        return this.prts$allEntities.length;
    }

    @Override
    public EntityAccess[] prts$allEntities() {
        return this.prts$allEntities;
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
