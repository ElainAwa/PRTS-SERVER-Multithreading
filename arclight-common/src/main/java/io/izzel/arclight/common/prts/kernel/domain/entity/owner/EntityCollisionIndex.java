/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/** Tracks entity subclasses that override hard-collision predicates so section collision queries
 * skip dense non-collidable clusters such as item piles in O(1) while preserving exact vanilla
 * and modded collision semantics. */
public final class EntityCollisionIndex {

    public static final EntityAccess[] EMPTY = new EntityAccess[0];

    private static final ClassValue<Boolean> MAY_BE_COLLIDED_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Entity.class.isAssignableFrom(type)) {
                return Boolean.TRUE;
            }
            return overridesMethodBeforeEntity(type, "canBeCollidedWith");
        }
    };

    private static final ClassValue<Boolean> USES_DEFAULT_CAN_COLLIDE_WITH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!Entity.class.isAssignableFrom(type)) {
                return Boolean.FALSE;
            }
            return !overridesMethodBeforeEntity(type, "canCollideWith", Entity.class);
        }
    };

    private static boolean overridesMethodBeforeEntity(Class<?> type, String name, Class<?>... params) {
        for (Class<?> cur = type; cur != null && cur != Entity.class && cur != Object.class; cur = cur.getSuperclass()) {
            try {
                cur.getDeclaredMethod(name, params);
                return true;
            } catch (NoSuchMethodException ignored) {
                // Keep walking up to Entity.class.
            } catch (LinkageError | SecurityException ignored) {
                return true;
            }
        }
        return false;
    }

    private EntityCollisionIndex() {
    }

    /** Duck bridge on EntitySection exposing its copy-on-write entities, collidables, and O(1) item count. */
    public interface SectionBridge {
        default EntityAccess[] prts$allEntities() {
            return EMPTY;
        }

        EntityAccess[] prts$collidableEntities();

        int prts$itemEntityCount();
    }

    /** Duck bridge on EntitySectionStorage for zero-allocation hard-collision and item checks. */
    public interface StorageBridge {
        List<VoxelShape> prts$collectHardEntityCollisions(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable Collection<? extends Entity> partEntities);

        boolean prts$hasItemEntitiesInBox(
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ);
    }

    /** Returns true if the entity's class may return true from {@code Entity#canBeCollidedWith()}. */
    public static boolean mayBeCollidedWith(@Nullable Object entity) {
        return entity != null && MAY_BE_COLLIDED_WITH.get(entity.getClass());
    }

    /** Returns true if the entity inherits vanilla {@code Entity#canCollideWith(Entity)} unchanged. */
    public static boolean usesDefaultCanCollideWith(@Nullable Entity entity) {
        return entity != null && USES_DEFAULT_CAN_COLLIDE_WITH.get(entity.getClass());
    }

    /** Appends an entity to a copy-on-write collidable array. */
    public static EntityAccess[] appendEntity(EntityAccess[] current, EntityAccess entity) {
        int len = current.length;
        if (len == 0) {
            return new EntityAccess[]{entity};
        }
        EntityAccess[] next = Arrays.copyOf(current, len + 1);
        next[len] = entity;
        return next;
    }

    /** Removes one occurrence of an entity from a copy-on-write collidable array. */
    public static EntityAccess[] removeEntity(EntityAccess[] current, EntityAccess entity) {
        int len = current.length;
        if (len == 0) {
            return EMPTY;
        }
        int idx = -1;
        for (int i = 0; i < len; i++) {
            if (current[i] == entity) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return current;
        }
        if (len == 1) {
            return EMPTY;
        }
        EntityAccess[] next = new EntityAccess[len - 1];
        if (idx > 0) {
            System.arraycopy(current, 0, next, 0, idx);
        }
        if (idx < len - 1) {
            System.arraycopy(current, idx + 1, next, idx, len - idx - 1);
        }
        return next;
    }

    /** Appends matching collision shapes from a section's collidable entity array. */
    @Nullable
    public static ImmutableList.Builder<VoxelShape> collectFromArray(
            EntityAccess[] candidates,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable ImmutableList.Builder<VoxelShape> builder) {
        for (int i = 0, n = candidates.length; i < n; i++) {
            EntityAccess access = candidates[i];
            if (!(access instanceof Entity candidate) || candidate == entity) {
                continue;
            }
            AABB cBox = candidate.getBoundingBox();
            if (!cBox.intersects(minX, minY, minZ, maxX, maxY, maxZ) || candidate.isSpectator()) {
                continue;
            }
            boolean collides = entity == null
                ? candidate.canBeCollidedWith()
                : entity.canCollideWith(candidate);
            if (collides) {
                if (builder == null) {
                    builder = ImmutableList.builder();
                }
                builder.add(Shapes.create(cBox));
            }
        }
        return builder;
    }

    /** Appends matching collision shapes from multipart entities such as dragon or modded boss parts. */
    @Nullable
    public static ImmutableList.Builder<VoxelShape> collectFromParts(
            @Nullable Collection<? extends Entity> partEntities,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ,
            @Nullable Entity entity,
            @Nullable ImmutableList.Builder<VoxelShape> builder) {
        if (partEntities == null || partEntities.isEmpty()) {
            return builder;
        }
        for (Entity candidate : partEntities) {
            if (candidate == null || candidate == entity) {
                continue;
            }
            AABB cBox = candidate.getBoundingBox();
            if (!cBox.intersects(minX, minY, minZ, maxX, maxY, maxZ) || candidate.isSpectator()) {
                continue;
            }
            boolean collides = entity == null
                ? candidate.canBeCollidedWith()
                : entity.canCollideWith(candidate);
            if (collides) {
                if (builder == null) {
                    builder = ImmutableList.builder();
                }
                builder.add(Shapes.create(cBox));
            }
        }
        return builder;
    }
}
