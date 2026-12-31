/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.Entity;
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

/** Maintains swap-remove dense entity and collidable buffers with lazy immutable snapshots and
 * an O(1) ItemEntity count per EntitySection so concurrent cross-section moves stay immediately
 * visible without iterator corruption or O(N^2) copy amplification under dense entity clusters. */
@Mixin(EntitySection.class)
public abstract class PrtsEntitySectionCollisionMixin<T extends EntityAccess>
        implements EntityCollisionIndex.SectionBridge {

    @Shadow
    @Final
    private ClassInstanceMultiMap<T> storage;

    @Unique
    private final EntityCollisionIndex.DenseEntityBuffer prts$allBuffer =
        new EntityCollisionIndex.DenseEntityBuffer();

    @Unique
    private final EntityCollisionIndex.DenseEntityBuffer prts$collidableBuffer =
        new EntityCollisionIndex.DenseEntityBuffer();

    @Unique
    private volatile int prts$itemCount;

    /** @author PRTS @reason Synchronize section mutations with O(1) dense buffers and lazy snapshots. */
    @Overwrite
    public void add(T entity) {
        if (entity == null) {
            return;
        }
        boolean item = entity instanceof ItemEntity;
        boolean collidable = EntityCollisionIndex.mayBeCollidedWith(entity);
        synchronized (this) {
            this.storage.add(entity);
            this.prts$allBuffer.add(entity);
            if (item) {
                this.prts$itemCount++;
            }
            if (collidable) {
                this.prts$collidableBuffer.add(entity);
            }
        }
    }

    /** @author PRTS @reason Synchronize section removals with O(1) swap-remove dense buffers. */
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
            this.prts$allBuffer.remove(entity);
            if (item && this.prts$itemCount > 0) {
                this.prts$itemCount--;
            }
            if (collidable) {
                this.prts$collidableBuffer.remove(entity);
            }
            return true;
        }
    }

    /** @author PRTS @reason Lock-free zero-copy segment scan for bounding-box entity queries. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public AbortableIterationConsumer.Continuation getEntities(
            AABB box, AbortableIterationConsumer<T> consumer) {
        EntityCollisionIndex.Segment seg = this.prts$allBuffer.segment();
        EntityAccess[] arr = seg.data;
        int limit = seg.tail;
        for (int i = 0; i < limit; i++) {
            EntityAccess entity = arr[i];
            if (entity != null && entity.getBoundingBox().intersects(box)
                && consumer.accept((T) entity).shouldAbort()) {
                return AbortableIterationConsumer.Continuation.ABORT;
            }
        }
        return AbortableIterationConsumer.Continuation.CONTINUE;
    }

    /** @author PRTS @reason Typed bucket fast-path skipping dense item piles plus zero-copy segment scan. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public <U extends T> AbortableIterationConsumer.Continuation getEntities(
            EntityTypeTest<T, U> filter, AABB box,
            AbortableIterationConsumer<? super U> consumer) {
        Class<? extends T> baseClass = filter.getBaseClass();
        if (this.prts$itemCount == 0 && baseClass == ItemEntity.class) {
            return AbortableIterationConsumer.Continuation.CONTINUE;
        }
        int total = this.prts$allBuffer.size();
        if (total == 0) {
            return AbortableIterationConsumer.Continuation.CONTINUE;
        }
        if (total > 16
            && baseClass != Entity.class
            && baseClass != EntityAccess.class
            && baseClass != ItemEntity.class
            && (Object) this.storage instanceof EntityCollisionIndex.ClassBucketBridge bucketBridge) {
            Object[] typedSnap = bucketBridge.prts$findBucketSnapshot(baseClass);
            if (typedSnap != null) {
                for (int i = 0; i < typedSnap.length; i++) {
                    EntityAccess entity = (EntityAccess) typedSnap[i];
                    U cast = filter.tryCast((T) entity);
                    if (cast != null && entity.getBoundingBox().intersects(box)
                        && consumer.accept(cast).shouldAbort()) {
                        return AbortableIterationConsumer.Continuation.ABORT;
                    }
                }
                return AbortableIterationConsumer.Continuation.CONTINUE;
            }
        }
        EntityCollisionIndex.Segment seg = this.prts$allBuffer.segment();
        EntityAccess[] arr = seg.data;
        int limit = seg.tail;
        for (int i = 0; i < limit; i++) {
            EntityAccess entity = arr[i];
            if (entity == null) {
                continue;
            }
            U cast = filter.tryCast((T) entity);
            if (cast != null && entity.getBoundingBox().intersects(box)
                && consumer.accept(cast).shouldAbort()) {
                return AbortableIterationConsumer.Continuation.ABORT;
            }
        }
        return AbortableIterationConsumer.Continuation.CONTINUE;
    }

    /** @author PRTS @reason Lock-free empty check from dense entity buffer. */
    @Overwrite
    public boolean isEmpty() {
        return this.prts$allBuffer.isEmpty();
    }

    /** @author PRTS @reason Lock-free stream view over lazily published immutable snapshot. */
    @Overwrite
    @SuppressWarnings("unchecked")
    public Stream<T> getEntities() {
        EntityAccess[] snap = this.prts$allBuffer.snapshot();
        return snap.length == 0 ? Stream.empty() : (Stream<T>) Arrays.stream(snap);
    }

    /** @author PRTS @reason Lock-free size from dense entity buffer. */
    @Overwrite
    public int size() {
        return this.prts$allBuffer.size();
    }

    @Override
    public EntityAccess[] prts$allEntities() {
        return this.prts$allBuffer.snapshot();
    }

    @Override
    public EntityAccess[] prts$collidableEntities() {
        return this.prts$collidableBuffer.snapshot();
    }

    @Override
    public int prts$itemEntityCount() {
        return this.prts$itemCount;
    }
}
