/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.google.common.collect.ImmutableList;
import io.izzel.arclight.common.bridge.core.world.level.entity.PersistentEntitySectionManagerBridge;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.EntityCollisionIndex;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/** Overrides EntityGetter#getEntityCollisions on ServerLevel to query per-section hard-collidable
 * indices in O(1) when the moving entity uses default collision rules, avoiding O(N^2) scans over
 * dense non-collidable entity piles while falling back to vanilla semantics for custom colliders. */
@Mixin(ServerLevel.class)
public abstract class PrtsServerLevelEntityCollisionMixin {

    @Shadow
    @Final
    private PersistentEntitySectionManager<Entity> entityManager;

    @Shadow
    @Final
    @Mutable
    Int2ObjectMap<? extends Entity> dragonParts;

    @Shadow
    public abstract LevelEntityGetter<Entity> getEntities();

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$concurrentDragonParts(CallbackInfo ci) {
        Int2ObjectMap existing = this.dragonParts;
        if (!(existing instanceof EntityCollisionIndex.ConcurrentPartEntityMap)) {
            EntityCollisionIndex.ConcurrentPartEntityMap concurrent =
                new EntityCollisionIndex.ConcurrentPartEntityMap();
            if (existing != null && !existing.isEmpty()) {
                concurrent.putAll(existing);
            }
            this.dragonParts = concurrent;
        }
    }

    public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB collisionBox) {
        if (collisionBox.getSize() < 1.0E-7D) {
            return List.of();
        }
        if ((entity == null || EntityCollisionIndex.usesDefaultCanCollideWith(entity))
                && this.getEntities() == this.entityManager.getEntityGetter()) {
            Object storage = ((PersistentEntitySectionManagerBridge) this.entityManager).getSectionStorage();
            if (storage instanceof EntityCollisionIndex.StorageBridge fastStorage) {
                ProfilerFiller profiler = ((ServerLevel) (Object) this).getProfiler();
                profiler.incrementCounter("getEntities");
                Collection<? extends Entity> parts = this.dragonParts.isEmpty() ? null : this.dragonParts.values();
                return fastStorage.prts$collectHardEntityCollisions(
                    collisionBox.minX - 1.0E-7D, collisionBox.minY - 1.0E-7D, collisionBox.minZ - 1.0E-7D,
                    collisionBox.maxX + 1.0E-7D, collisionBox.maxY + 1.0E-7D, collisionBox.maxZ + 1.0E-7D,
                    entity, parts);
            }
        }
        Predicate<Entity> predicate = entity == null
            ? EntitySelector.CAN_BE_COLLIDED_WITH
            : EntitySelector.NO_SPECTATORS.and(entity::canCollideWith);
        List<Entity> collided = ((ServerLevel) (Object) this).getEntities(
            entity, collisionBox.inflate(1.0E-7D), predicate);
        if (collided.isEmpty()) {
            return List.of();
        }
        ImmutableList.Builder<VoxelShape> builder = ImmutableList.builderWithExpectedSize(collided.size());
        for (int i = 0, n = collided.size(); i < n; i++) {
            builder.add(Shapes.create(collided.get(i).getBoundingBox()));
        }
        return builder.build();
    }
}
