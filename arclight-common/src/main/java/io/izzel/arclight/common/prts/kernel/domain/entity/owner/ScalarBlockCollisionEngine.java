/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.entity.owner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Data-oriented 2-bit per-block collision classification and zero-allocation scalar AABB
 * collision fast path. Every LevelChunkSection lazily builds a 1 KB {@code long[128]} bitmap
 * (2 bits per block: 0=Air, 1=FullCube, 2=EmptyShape, 3=ComplexVoxelShape) synchronized on block
 * writes. When all blocks intersecting an entity's movement sweep are air, empty, or provably
 * static full cubes, {@link #tryCollideBoundingBox} resolves axis collisions in pure scalar
 * doubles with bit-exact 0.0 ULP equivalence to {@link Shapes#collide}, seamlessly falling back
 * to vanilla {@link VoxelShape} resolution whenever any complex block is encountered.
 */
public final class ScalarBlockCollisionEngine {

    /** Block is air ({@code state.isAir()}). */
    public static final int CODE_AIR = 0;
    /** Block provably returns {@link Shapes#block()} for every position and {@link CollisionContext}. */
    public static final int CODE_FULL_CUBE = 1;
    /** Block provably returns {@link Shapes#empty()} for every position and {@link CollisionContext}. */
    public static final int CODE_EMPTY = 2;
    /** Block has non-cube, dynamic, context-dependent, or large collision shape; use vanilla path. */
    public static final int CODE_COMPLEX = 3;

    private static final double EPSILON = 1.0E-7D;
    private static final int MAX_SCALAR_CUBES = 256;
    private static final VarHandle LONG_ARRAY_HANDLE = MethodHandles.arrayElementVarHandle(long[].class);

    /** Accessor bridge implemented on {@link BlockBehaviour}. */
    public interface BlockCollisionFlagBridge {
        boolean prts$hasCollision();
    }

    /** Cached 2-bit collision class bridge implemented on {@link BlockBehaviour.BlockStateBase}. */
    public interface BlockStateCollisionClassBridge {
        int prts$collisionClass();
    }

    /** Per-section 1 KB 2-bit collision bitmap bridge implemented on {@link LevelChunkSection}. */
    public interface SectionCollisionBitmapBridge {
        /** Returns the 2-bit collision code for section-local coordinates {@code (lx, ly, lz)}. */
        int prts$getCollisionCode(int lx, int ly, int lz);

        /** Ensures and returns the 128-long 2-bit collision bitmap for this section. */
        long[] prts$ensureCollisionBitmap();
    }

    private static final class ScalarScratch {
        final int[] coords = new int[MAX_SCALAR_CUBES * 3];
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    }

    private static final ThreadLocal<ScalarScratch> SCRATCH = ThreadLocal.withInitial(ScalarScratch::new);

    private static final boolean REFLECT_METHODS_AVAILABLE = probeBlockBehaviourMethods();

    // 0 = overrides getCollisionShape (complex), 1 = static getCollisionShape but overrides getShape,
    // 2 = neither getCollisionShape nor getShape overridden.
    private static final ClassValue<Byte> BLOCK_SHAPE_TIER = new ClassValue<>() {
        @Override
        protected Byte computeValue(Class<?> type) {
            if (!REFLECT_METHODS_AVAILABLE || !BlockBehaviour.class.isAssignableFrom(type)) {
                return (byte) 0;
            }
            if (overridesMethod(type, "getCollisionShape")) {
                return (byte) 0;
            }
            return overridesMethod(type, "getShape") ? (byte) 1 : (byte) 2;
        }
    };

    private ScalarBlockCollisionEngine() {
    }

    private static boolean probeBlockBehaviourMethods() {
        try {
            BlockBehaviour.class.getDeclaredMethod("getCollisionShape",
                BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class);
            BlockBehaviour.class.getDeclaredMethod("getShape",
                BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean overridesMethod(Class<?> type, String methodName) {
        Class<?> cur = type;
        while (cur != null && cur != BlockBehaviour.class) {
            try {
                Method m = cur.getDeclaredMethod(methodName,
                    BlockState.class, BlockGetter.class, BlockPos.class, CollisionContext.class);
                if (m != null) {
                    return true;
                }
            } catch (NoSuchMethodException ignored) {
                // Continue walking toward BlockBehaviour.
            } catch (Throwable ignored) {
                return true;
            }
            cur = cur.getSuperclass();
        }
        return false;
    }

    /** Classifies {@code state} into one of {@link #CODE_AIR}, {@link #CODE_FULL_CUBE},
     * {@link #CODE_EMPTY}, or {@link #CODE_COMPLEX}. Any uncertain or overridden block fails closed
     * to {@link #CODE_COMPLEX}. */
    public static int classifyBlockState(BlockState state) {
        if (state == null || state.isAir()) {
            return CODE_AIR;
        }
        Block block = state.getBlock();
        if (block == null || block == Blocks.MOVING_PISTON || block.hasDynamicShape()) {
            return CODE_COMPLEX;
        }
        byte tier = BLOCK_SHAPE_TIER.get(block.getClass());
        if (tier == 0) {
            return CODE_COMPLEX;
        }
        boolean hasCollision;
        if ((Object) block instanceof BlockCollisionFlagBridge bridge) {
            hasCollision = bridge.prts$hasCollision();
        } else {
            return CODE_COMPLEX;
        }
        if (!hasCollision) {
            return CODE_EMPTY;
        }
        if (tier != 2) {
            return CODE_COMPLEX;
        }
        try {
            if (state.hasLargeCollisionShape()) {
                return CODE_COMPLEX;
            }
            VoxelShape shape = state.getCollisionShape(
                EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            if (shape == Shapes.block()) {
                return CODE_FULL_CUBE;
            }
            if (shape.isEmpty()) {
                return CODE_EMPTY;
            }
        } catch (Throwable ignored) {
            // Fall through to CODE_COMPLEX.
        }
        return CODE_COMPLEX;
    }

    /** Returns the cached 2-bit collision code for {@code state}. */
    public static int collisionCodeOf(BlockState state) {
        if (state == null) {
            return CODE_AIR;
        }
        if ((Object) state instanceof BlockStateCollisionClassBridge bridge) {
            return bridge.prts$collisionClass();
        }
        return classifyBlockState(state);
    }

    /** Reads the 2-bit code at section-local {@code (lx, ly, lz)} with acquire semantics. */
    public static int readBitmap(long[] bitmap, int lx, int ly, int lz) {
        int idx = (ly << 8) | (lz << 4) | lx;
        long word = (long) LONG_ARRAY_HANDLE.getAcquire(bitmap, idx >>> 5);
        return (int) ((word >>> ((idx & 31) << 1)) & 3L);
    }

    /** Atomically writes the 2-bit code at section-local {@code (lx, ly, lz)} using VarHandle CAS. */
    public static void writeBitmap(long[] bitmap, int lx, int ly, int lz, int code) {
        int idx = (ly << 8) | (lz << 4) | lx;
        int wordIdx = idx >>> 5;
        int shift = (idx & 31) << 1;
        long mask = 3L << shift;
        long bits = (code & 3L) << shift;
        long prev;
        long next;
        do {
            prev = (long) LONG_ARRAY_HANDLE.getOpaque(bitmap, wordIdx);
            next = (prev & ~mask) | bits;
            if (prev == next) {
                return;
            }
        } while (!LONG_ARRAY_HANDLE.compareAndSet(bitmap, wordIdx, prev, next));
    }

    /** Zero-allocation scalar fast path for {@link Entity#collideBoundingBox}. Returns null when
     * the sweep encounters any complex VoxelShape, world border proximity, or non-standard Level,
     * signaling the caller to execute vanilla {@code collideBoundingBox}. */
    public static Vec3 tryCollideBoundingBox(Entity entity, Vec3 vec, AABB box, Level level,
                                             List<VoxelShape> potentialHits) {
        if (level == null || level.getClass() != ServerLevel.class || vec == null || box == null) {
            return null;
        }
        double dx = vec.x;
        double dy = vec.y;
        double dz = vec.z;
        if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
            return null;
        }
        if (dx == 0.0D && dy == 0.0D && dz == 0.0D) {
            return vec;
        }
        double minX = box.minX;
        double minY = box.minY;
        double minZ = box.minZ;
        double maxX = box.maxX;
        double maxY = box.maxY;
        double maxZ = box.maxZ;

        double expMinX = dx < 0.0D ? minX + dx : minX;
        double expMaxX = dx > 0.0D ? maxX + dx : maxX;
        double expMinY = dy < 0.0D ? minY + dy : minY;
        double expMaxY = dy > 0.0D ? maxY + dy : maxY;
        double expMinZ = dz < 0.0D ? minZ + dz : minZ;
        double expMaxZ = dz > 0.0D ? maxZ + dz : maxZ;

        if (entity != null) {
            WorldBorder border = level.getWorldBorder();
            double margin = Math.max(16.0D, Math.max(expMaxX - expMinX, expMaxZ - expMinZ) * 2.0D + 4.0D);
            if (expMinX <= border.getMinX() + margin || expMaxX >= border.getMaxX() - margin
                    || expMinZ <= border.getMinZ() + margin || expMaxZ >= border.getMaxZ() - margin) {
                return null;
            }
        }

        int x0 = Mth.floor(expMinX - EPSILON) - 1;
        int x1 = Mth.floor(expMaxX + EPSILON) + 1;
        int y0 = Mth.floor(expMinY - EPSILON) - 1;
        int y1 = Mth.floor(expMaxY + EPSILON) + 1;
        int z0 = Mth.floor(expMinZ - EPSILON) - 1;
        int z1 = Mth.floor(expMaxZ + EPSILON) + 1;

        // Avoid huge scans (e.g., high-speed projectiles) blowing out the fixed scratch buffer.
        long volume = (long) (x1 - x0 + 1) * (long) (y1 - y0 + 1) * (long) (z1 - z0 + 1);
        if (volume <= 0L || volume > 4096L) {
            return null;
        }

        ScalarScratch scratch = SCRATCH.get();
        int[] coords = scratch.coords;
        int cubeCount = 0;
        CollisionContext lazyContext = null;

        int minChunkX = x0 >> 4;
        int maxChunkX = x1 >> 4;
        int minChunkZ = z0 >> 4;
        int maxChunkZ = z1 >> 4;
        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight() - 1;
        int clampedY0 = Math.max(y0, minBuildY);
        int clampedY1 = Math.min(y1, maxBuildY);

        if (clampedY0 <= clampedY1) {
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                int lxStart = Math.max(x0, cx << 4);
                int lxEnd = Math.min(x1, (cx << 4) + 15);
                for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                    BlockGetter chunkGetter = level.getChunkForCollisions(cx, cz);
                    if (chunkGetter == null) {
                        continue;
                    }
                    if (!(chunkGetter instanceof LevelChunk lc)) {
                        return null;
                    }
                    LevelChunkSection[] sections = lc.getSections();
                    int lzStart = Math.max(z0, cz << 4);
                    int lzEnd = Math.min(z1, (cz << 4) + 15);
                    int secStart = lc.getSectionIndex(clampedY0);
                    int secEnd = lc.getSectionIndex(clampedY1);
                    if (secStart < 0) secStart = 0;
                    if (secEnd >= sections.length) secEnd = sections.length - 1;
                    for (int secIdx = secStart; secIdx <= secEnd; secIdx++) {
                        LevelChunkSection section = sections[secIdx];
                        if (section == null || section.hasOnlyAir()) {
                            continue;
                        }
                        if (!((Object) section instanceof SectionCollisionBitmapBridge bridge)) {
                            return null;
                        }
                        long[] bitmap = bridge.prts$ensureCollisionBitmap();
                        if (bitmap == null) {
                            return null;
                        }
                        int secBaseY = lc.getSectionYFromSectionIndex(secIdx) << 4;
                        int lyStart = Math.max(clampedY0, secBaseY);
                        int lyEnd = Math.min(clampedY1, secBaseY + 15);
                        for (int y = lyStart; y <= lyEnd; y++) {
                            int yEdge = (y == y0 || y == y1) ? 1 : 0;
                            int ly = y & 15;
                            for (int z = lzStart; z <= lzEnd; z++) {
                                int yzEdge = yEdge + ((z == z0 || z == z1) ? 1 : 0);
                                int lz = z & 15;
                                for (int x = lxStart; x <= lxEnd; x++) {
                                    int type = yzEdge + ((x == x0 || x == x1) ? 1 : 0);
                                    if (type == 3) {
                                        continue;
                                    }
                                    int code = readBitmap(bitmap, x & 15, ly, lz);
                                    if (code == CODE_AIR || code == CODE_EMPTY) {
                                        continue;
                                    }
                                    if (code == CODE_FULL_CUBE) {
                                        if (type != 0) {
                                            continue;
                                        }
                                        if (expMinX < x + 1.0D && expMaxX > x
                                                && expMinY < y + 1.0D && expMaxY > y
                                                && expMinZ < z + 1.0D && expMaxZ > z) {
                                            if (cubeCount >= MAX_SCALAR_CUBES) {
                                                return null;
                                            }
                                            int base = cubeCount * 3;
                                            coords[base] = x;
                                            coords[base + 1] = y;
                                            coords[base + 2] = z;
                                            cubeCount++;
                                        }
                                        continue;
                                    }
                                    // CODE_COMPLEX: check cheap edge filter and empty shape before bailing.
                                    BlockState state = section.getBlockState(x & 15, ly, lz);
                                    if (type == 1 && !state.hasLargeCollisionShape()) {
                                        continue;
                                    }
                                    if (type == 2 && !state.is(Blocks.MOVING_PISTON)) {
                                        continue;
                                    }
                                    if (lazyContext == null) {
                                        lazyContext = entity == null
                                            ? CollisionContext.empty() : CollisionContext.of(entity);
                                    }
                                    VoxelShape shape = state.getCollisionShape(
                                        level, scratch.pos.set(x, y, z), lazyContext);
                                    if (shape.isEmpty()) {
                                        continue;
                                    }
                                    if (shape == Shapes.block()) {
                                        if (expMinX < x + 1.0D && expMaxX > x
                                                && expMinY < y + 1.0D && expMaxY > y
                                                && expMinZ < z + 1.0D && expMaxZ > z) {
                                            if (cubeCount >= MAX_SCALAR_CUBES) {
                                                return null;
                                            }
                                            int base = cubeCount * 3;
                                            coords[base] = x;
                                            coords[base + 1] = y;
                                            coords[base + 2] = z;
                                            cubeCount++;
                                        }
                                        continue;
                                    }
                                    return null;
                                }
                            }
                        }
                    }
                }
            }
        }

        boolean hasPotentialHits = potentialHits != null && !potentialHits.isEmpty();
        if (cubeCount == 0 && !hasPotentialHits) {
            return vec;
        }
        AABB curBox = hasPotentialHits ? box : null;
        if (dy != 0.0D) {
            if (hasPotentialHits) {
                dy = Shapes.collide(Direction.Axis.Y, curBox, potentialHits, dy);
            }
            if (dy != 0.0D && cubeCount > 0) {
                dy = collideFullCubesY(minX, maxX, minY, maxY, minZ, maxZ, coords, cubeCount, dy);
            }
            if (dy != 0.0D) {
                minY += dy;
                maxY += dy;
                if (hasPotentialHits) {
                    curBox = curBox.move(0.0D, dy, 0.0D);
                }
            }
        }
        boolean zFirst = Math.abs(dx) < Math.abs(dz);
        if (zFirst && dz != 0.0D) {
            if (hasPotentialHits) {
                dz = Shapes.collide(Direction.Axis.Z, curBox, potentialHits, dz);
            }
            if (dz != 0.0D && cubeCount > 0) {
                dz = collideFullCubesZ(minX, maxX, minY, maxY, minZ, maxZ, coords, cubeCount, dz);
            }
            if (dz != 0.0D) {
                minZ += dz;
                maxZ += dz;
                if (hasPotentialHits) {
                    curBox = curBox.move(0.0D, 0.0D, dz);
                }
            }
        }
        if (dx != 0.0D) {
            if (hasPotentialHits) {
                dx = Shapes.collide(Direction.Axis.X, curBox, potentialHits, dx);
            }
            if (dx != 0.0D && cubeCount > 0) {
                dx = collideFullCubesX(minX, maxX, minY, maxY, minZ, maxZ, coords, cubeCount, dx);
            }
            if (!zFirst && dx != 0.0D) {
                minX += dx;
                maxX += dx;
                if (hasPotentialHits) {
                    curBox = curBox.move(dx, 0.0D, 0.0D);
                }
            }
        }
        if (!zFirst && dz != 0.0D) {
            if (hasPotentialHits) {
                dz = Shapes.collide(Direction.Axis.Z, curBox, potentialHits, dz);
            }
            if (dz != 0.0D && cubeCount > 0) {
                dz = collideFullCubesZ(minX, maxX, minY, maxY, minZ, maxZ, coords, cubeCount, dz);
            }
        }
        return new Vec3(dx, dy, dz);
    }

    /** Exact 0.0 ULP scalar equivalent of {@link Shapes#collide} along Y against unit cubes. */
    public static double collideFullCubesY(double minX, double maxX, double minY, double maxY,
                                           double minZ, double maxZ,
                                           int[] coords, int count, double dy) {
        for (int i = 0, end = count * 3; i < end; i += 3) {
            if (Math.abs(dy) < EPSILON) {
                return 0.0D;
            }
            int bx = coords[i];
            int by = coords[i + 1];
            int bz = coords[i + 2];
            if (minX + EPSILON < bx + 1.0D && maxX - EPSILON >= bx
                    && minZ + EPSILON < bz + 1.0D && maxZ - EPSILON >= bz) {
                if (dy > 0.0D) {
                    if (maxY - EPSILON < by) {
                        double dist = by - maxY;
                        if (dist >= -EPSILON) {
                            dy = Math.min(dy, dist);
                        }
                    }
                } else if (dy < 0.0D) {
                    if (minY + EPSILON >= by + 1.0D) {
                        double dist = (by + 1.0D) - minY;
                        if (dist <= EPSILON) {
                            dy = Math.max(dy, dist);
                        }
                    }
                }
            }
        }
        return dy;
    }

    /** Exact 0.0 ULP scalar equivalent of {@link Shapes#collide} along X against unit cubes. */
    public static double collideFullCubesX(double minX, double maxX, double minY, double maxY,
                                           double minZ, double maxZ,
                                           int[] coords, int count, double dx) {
        for (int i = 0, end = count * 3; i < end; i += 3) {
            if (Math.abs(dx) < EPSILON) {
                return 0.0D;
            }
            int bx = coords[i];
            int by = coords[i + 1];
            int bz = coords[i + 2];
            if (minY + EPSILON < by + 1.0D && maxY - EPSILON >= by
                    && minZ + EPSILON < bz + 1.0D && maxZ - EPSILON >= bz) {
                if (dx > 0.0D) {
                    if (maxX - EPSILON < bx) {
                        double dist = bx - maxX;
                        if (dist >= -EPSILON) {
                            dx = Math.min(dx, dist);
                        }
                    }
                } else if (dx < 0.0D) {
                    if (minX + EPSILON >= bx + 1.0D) {
                        double dist = (bx + 1.0D) - minX;
                        if (dist <= EPSILON) {
                            dx = Math.max(dx, dist);
                        }
                    }
                }
            }
        }
        return dx;
    }

    /** Exact 0.0 ULP scalar equivalent of {@link Shapes#collide} along Z against unit cubes. */
    public static double collideFullCubesZ(double minX, double maxX, double minY, double maxY,
                                           double minZ, double maxZ,
                                           int[] coords, int count, double dz) {
        for (int i = 0, end = count * 3; i < end; i += 3) {
            if (Math.abs(dz) < EPSILON) {
                return 0.0D;
            }
            int bx = coords[i];
            int by = coords[i + 1];
            int bz = coords[i + 2];
            if (minX + EPSILON < bx + 1.0D && maxX - EPSILON >= bx
                    && minY + EPSILON < by + 1.0D && maxY - EPSILON >= by) {
                if (dz > 0.0D) {
                    if (maxZ - EPSILON < bz) {
                        double dist = bz - maxZ;
                        if (dist >= -EPSILON) {
                            dz = Math.min(dz, dist);
                        }
                    }
                } else if (dz < 0.0D) {
                    if (minZ + EPSILON >= bz + 1.0D) {
                        double dist = (bz + 1.0D) - minZ;
                        if (dist <= EPSILON) {
                            dz = Math.max(dz, dist);
                        }
                    }
                }
            }
        }
        return dz;
    }

    /** Zero-allocation replacement for {@code level.getBlockStatesIfLoaded(box).noneMatch(s -> s.is(FIRE) || s.is(LAVA))}
     * in {@link Entity#move}. Returns {@code 1} for true (none matched), {@code 0} for false
     * (fire/lava found), or {@code -1} to fall back to vanilla Stream evaluation. */
    public static int tryNoneMatchFireOrLava(Level level, AABB box) {
        if (level == null || level.getClass() != ServerLevel.class || box == null) {
            return -1;
        }
        int x0 = Mth.floor(box.minX);
        int x1 = Mth.floor(box.maxX);
        int y0 = Mth.floor(box.minY);
        int y1 = Mth.floor(box.maxY);
        int z0 = Mth.floor(box.minZ);
        int z1 = Mth.floor(box.maxZ);
        if (!level.hasChunksAt(x0, y0, z0, x1, y1, z1)) {
            return 1;
        }
        int minBuildY = level.getMinBuildHeight();
        int maxBuildY = level.getMaxBuildHeight() - 1;
        int clampedY0 = Math.max(y0, minBuildY);
        int clampedY1 = Math.min(y1, maxBuildY);
        if (clampedY0 > clampedY1) {
            return 1;
        }
        int minCx = x0 >> 4;
        int maxCx = x1 >> 4;
        int minCz = z0 >> 4;
        int maxCz = z1 >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            int lx0 = Math.max(x0, cx << 4);
            int lx1 = Math.min(x1, (cx << 4) + 15);
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk lc = level.getChunkSource().getChunkNow(cx, cz);
                if (lc == null) {
                    return -1;
                }
                LevelChunkSection[] sections = lc.getSections();
                int lz0 = Math.max(z0, cz << 4);
                int lz1 = Math.min(z1, (cz << 4) + 15);
                int secStart = Math.max(0, lc.getSectionIndex(clampedY0));
                int secEnd = Math.min(sections.length - 1, lc.getSectionIndex(clampedY1));
                for (int secIdx = secStart; secIdx <= secEnd; secIdx++) {
                    LevelChunkSection section = sections[secIdx];
                    if (section == null || section.hasOnlyAir()) {
                        continue;
                    }
                    int secBaseY = lc.getSectionYFromSectionIndex(secIdx) << 4;
                    int ly0 = Math.max(clampedY0, secBaseY);
                    int ly1 = Math.min(clampedY1, secBaseY + 15);
                    for (int y = ly0; y <= ly1; y++) {
                        int ly = y & 15;
                        for (int z = lz0; z <= lz1; z++) {
                            int lz = z & 15;
                            for (int x = lx0; x <= lx1; x++) {
                                BlockState state = section.getBlockState(x & 15, ly, lz);
                                if (!state.isAir()
                                        && (state.is(BlockTags.FIRE) || state.is(Blocks.LAVA))) {
                                    return 0;
                                }
                            }
                        }
                    }
                }
            }
        }
        return 1;
    }
}
