/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.ExplosionFastMath;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Accelerates {@link Explosion#explode} and {@link Explosion#getSeenPercent} when a parallel kernel
 * engine is enabled: caches per-block resistance across the 1,352 rays, deduplicates entity exposure
 * queries, and evaluates large entity exposure batches in parallel without altering events or order.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(Explosion.class)
public abstract class PrtsExplosionFastMixin {

    @Unique
    private static final int PRTS_CACHE_SIZE = 4096;
    @Unique
    private static final int PRTS_CACHE_MASK = PRTS_CACHE_SIZE - 1;
    @Unique
    private static final byte FLAG_HAS_RESIST = 1;
    @Unique
    private static final byte FLAG_OUT_OF_BOUNDS = 2;
    @Unique
    private static final byte FLAG_AIR = 4;
    @Unique
    private static final byte FLAG_ADDED = 8;

    @Shadow
    @Final
    private boolean fire;
    @Shadow
    @Final
    private Level level;
    @Shadow
    @Final
    private double x;
    @Shadow
    @Final
    private double y;
    @Shadow
    @Final
    private double z;
    @Shadow
    @Final
    private float radius;
    @Shadow
    @Final
    private ExplosionDamageCalculator damageCalculator;
    @Shadow
    @Final
    private ObjectArrayList<BlockPos> toBlow;

    @Unique
    private static final ThreadLocal<int[]> PRTS_STAMPS = ThreadLocal.withInitial(() -> new int[PRTS_CACHE_SIZE]);
    @Unique
    private static final ThreadLocal<long[]> PRTS_KEYS = ThreadLocal.withInitial(() -> new long[PRTS_CACHE_SIZE]);
    @Unique
    private static final ThreadLocal<float[]> PRTS_DECAY = ThreadLocal.withInitial(() -> new float[PRTS_CACHE_SIZE]);
    @Unique
    private static final ThreadLocal<byte[]> PRTS_FLAGS = ThreadLocal.withInitial(() -> new byte[PRTS_CACHE_SIZE]);
    @Unique
    private static final ThreadLocal<BlockState[]> PRTS_STATES = ThreadLocal.withInitial(() -> new BlockState[PRTS_CACHE_SIZE]);
    @Unique
    private static final ThreadLocal<int[]> PRTS_STAMP_GEN = ThreadLocal.withInitial(() -> new int[1]);
    @Unique
    private static final ThreadLocal<LongOpenHashSet> PRTS_BLOWN_SET = ThreadLocal.withInitial(() -> new LongOpenHashSet(512));
    @Unique
    private static final ThreadLocal<LongArrayList> PRTS_BLOWN_LIST = ThreadLocal.withInitial(() -> new LongArrayList(512));
    @Unique
    private static final ThreadLocal<IdentityHashMap<Entity, Float>> PRTS_SEEN_CACHE = new ThreadLocal<>();

    @Unique
    private IdentityHashMap<Entity, Float> prts$prevSeenCache;
    @Unique
    private boolean prts$pushedSeenCache;

    @ModifyConstant(method = "explode", constant = @Constant(intValue = 16, ordinal = 1), require = 1)
    private int prts$fastBlockRaycast(int originalBound) {
        if (!KernelSettings.explosionFast()) {
            return originalBound;
        }
        this.prts$runCachedBlockRaycast();
        return 0;
    }

    @Unique
    private void prts$runCachedBlockRaycast() {
        int[] stamps = PRTS_STAMPS.get();
        long[] keys = PRTS_KEYS.get();
        float[] decays = PRTS_DECAY.get();
        byte[] flags = PRTS_FLAGS.get();
        BlockState[] states = PRTS_STATES.get();
        int[] genBox = PRTS_STAMP_GEN.get();
        int stamp = ++genBox[0];
        if (stamp == 0) {
            Arrays.fill(stamps, 0);
            stamp = ++genBox[0];
        }
        LongOpenHashSet blownSet = PRTS_BLOWN_SET.get();
        LongArrayList blownList = PRTS_BLOWN_LIST.get();
        blownSet.clear();
        blownList.clear();

        Level lvl = this.level;
        Explosion self = (Explosion) (Object) this;
        ExplosionDamageCalculator calc = this.damageCalculator;
        boolean skipAir = !this.fire;
        int minY = lvl.getMinBuildHeight();
        int maxY = lvl.getMaxBuildHeight();
        RandomSource random = lvl.random;
        double ox = this.x;
        double oy = this.y;
        double oz = this.z;
        float rad = this.radius;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ChunkAccess lastChunk = null;
        int lastCx = Integer.MIN_VALUE;
        int lastCz = Integer.MIN_VALUE;

        double[] stepX = ExplosionFastMath.RAY_STEP_X;
        double[] stepY = ExplosionFastMath.RAY_STEP_Y;
        double[] stepZ = ExplosionFastMath.RAY_STEP_Z;

        for (int r = 0; r < ExplosionFastMath.RAY_COUNT; r++) {
            float power = rad * (0.7F + random.nextFloat() * 0.6F);
            double rx = ox;
            double ry = oy;
            double rz = oz;
            double sx = stepX[r];
            double sy = stepY[r];
            double sz = stepZ[r];

            int prevBx = Integer.MIN_VALUE;
            int prevBy = Integer.MIN_VALUE;
            int prevBz = Integer.MIN_VALUE;
            int prevSlot = -1;
            long prevPacked = 0L;
            byte prevFlag = 0;
            float prevDecay = 0.0F;
            BlockState prevState = null;

            while (power > 0.0F) {
                int bx = Mth.floor(rx);
                int by = Mth.floor(ry);
                int bz = Mth.floor(rz);

                byte f;
                float decay;
                BlockState state;
                long packed;
                int slot;

                if (bx == prevBx && by == prevBy && bz == prevBz) {
                    f = prevFlag;
                    decay = prevDecay;
                    state = prevState;
                    packed = prevPacked;
                    slot = prevSlot;
                } else {
                    if (by < minY || by >= maxY) {
                        break;
                    }
                    packed = BlockPos.asLong(bx, by, bz);
                    slot = ExplosionFastMath.cacheSlot(bx, by, bz, PRTS_CACHE_MASK);
                    if (stamps[slot] == stamp && keys[slot] == packed) {
                        f = flags[slot];
                        decay = decays[slot];
                        state = states[slot];
                    } else {
                        cursor.set(bx, by, bz);
                        if (!lvl.isInWorldBounds(cursor)) {
                            f = FLAG_OUT_OF_BOUNDS;
                            decay = 0.0F;
                            state = Blocks.AIR.defaultBlockState();
                        } else {
                            int cx = bx >> 4;
                            int cz = bz >> 4;
                            if (cx != lastCx || cz != lastCz || lastChunk == null) {
                                lastChunk = lvl.getChunk(cx, cz);
                                lastCx = cx;
                                lastCz = cz;
                            }
                            state = lastChunk.getBlockState(cursor);
                            FluidState fluid = state.getFluidState();
                            f = state.isAir() ? FLAG_AIR : 0;
                            if (f != 0 && fluid.isEmpty() && calc.getClass() == ExplosionDamageCalculator.class) {
                                decay = 0.0F;
                            } else {
                                Optional<Float> resist = calc.getBlockExplosionResistance(self, lvl, cursor, state, fluid);
                                if (resist.isPresent()) {
                                    f |= FLAG_HAS_RESIST;
                                    decay = (resist.get() + 0.3F) * 0.3F;
                                } else {
                                    decay = 0.0F;
                                }
                            }
                        }
                        stamps[slot] = stamp;
                        keys[slot] = packed;
                        flags[slot] = f;
                        decays[slot] = decay;
                        states[slot] = state;
                    }
                    prevBx = bx;
                    prevBy = by;
                    prevBz = bz;
                    prevSlot = slot;
                    prevPacked = packed;
                    prevFlag = f;
                    prevDecay = decay;
                    prevState = state;
                }

                if ((f & FLAG_OUT_OF_BOUNDS) != 0) {
                    break;
                }
                if ((f & FLAG_HAS_RESIST) != 0) {
                    power -= decay;
                }
                if (power > 0.0F && (f & FLAG_ADDED) == 0 && !(skipAir && (f & FLAG_AIR) != 0)) {
                    cursor.set(bx, by, bz);
                    if (calc.shouldBlockExplode(self, lvl, cursor, state, power)) {
                        if (blownSet.add(packed)) {
                            blownList.add(packed);
                        }
                        f |= FLAG_ADDED;
                        prevFlag = f;
                        if (stamps[slot] == stamp && keys[slot] == packed) {
                            flags[slot] = f;
                        }
                    }
                }
                rx += sx;
                ry += sy;
                rz += sz;
                power -= 0.22500001F;
            }
        }

        int count = blownList.size();
        for (int i = 0; i < count; i++) {
            this.toBlow.add(BlockPos.of(blownList.getLong(i)));
        }
    }

    @WrapOperation(method = "explode",
        at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
        require = 1)
    private Iterator<Entity> prts$prepareEntitySeenCache(List<Entity> list, Operation<Iterator<Entity>> original) {
        if (!KernelSettings.explosionFast() || list.isEmpty()) {
            return original.call(list);
        }
        IdentityHashMap<Entity, Float> cache = new IdentityHashMap<>(Math.max(16, list.size() * 2));
        this.prts$prevSeenCache = PRTS_SEEN_CACHE.get();
        PRTS_SEEN_CACHE.set(cache);
        this.prts$pushedSeenCache = true;

        int size = list.size();
        if (size >= 16 && this.level instanceof ServerLevel serverLevel) {
            double diameter = this.radius * 2.0F;
            Vec3 origin = new Vec3(this.x, this.y, this.z);
            Explosion self = (Explosion) (Object) this;
            float[] results = new float[size];
            boolean[] valid = new boolean[size];
            for (int i = 0; i < size; i++) {
                Entity e = list.get(i);
                if (!e.ignoreExplosion(self)) {
                    double dist = Math.sqrt(e.distanceToSqr(origin)) / diameter;
                    if (dist <= 1.0D) {
                        double dx = e.getX() - this.x;
                        double dy = (e instanceof PrimedTnt ? e.getY() : e.getEyeY()) - this.y;
                        double dz = e.getZ() - this.z;
                        if (dx * dx + dy * dy + dz * dz != 0.0D) {
                            valid[i] = true;
                        }
                    }
                }
            }
            AtomicInteger cursor = new AtomicInteger();
            int cpus = Math.max(2, Runtime.getRuntime().availableProcessors());
            int workers = Math.min(size - 1, Math.min(16, Math.max(2, cpus / 2)));
            ExecutorService pool = Util.backgroundExecutor();
            CountDownLatch latch = new CountDownLatch(workers);
            int launched = 0;
            if (pool != null && !pool.isShutdown() && !pool.isTerminated()) {
                for (int w = 0; w < workers; w++) {
                    try {
                        pool.execute(() -> {
                            try {
                                prts$drainSeenBatch(serverLevel, origin, list, valid, results, cursor, size);
                            } finally {
                                latch.countDown();
                            }
                        });
                        launched++;
                    } catch (Throwable rejected) {
                        latch.countDown();
                        break;
                    }
                }
            }
            for (int rem = launched; rem < workers; rem++) {
                latch.countDown();
            }
            prts$drainSeenBatch(serverLevel, origin, list, valid, results, cursor, size);
            boolean interrupted = false;
            while (true) {
                try {
                    latch.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            for (int i = 0; i < size; i++) {
                if (valid[i] && results[i] >= 0.0F) {
                    cache.put(list.get(i), results[i]);
                }
            }
        }
        return original.call(list);
    }

    @Unique
    private static void prts$drainSeenBatch(
            ServerLevel level,
            Vec3 origin,
            List<Entity> list,
            boolean[] valid,
            float[] results,
            AtomicInteger cursor,
            int size) {
        BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();
        ChunkAccess[] chunkSlot = new ChunkAccess[1];
        int[] chunkCoords = new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE};
        int idx;
        while ((idx = cursor.getAndIncrement()) < size) {
            if (!valid[idx]) {
                continue;
            }
            try {
                results[idx] = prts$computeSeenPercentFast(
                    level, origin, list.get(idx), scratchPos, chunkSlot, chunkCoords, true);
            } catch (Throwable ignored) {
                results[idx] = -1.0F;
            }
        }
    }

    @Inject(method = "explode", at = @At("RETURN"), require = 1)
    private void prts$clearEntitySeenCache(CallbackInfo ci) {
        if (this.prts$pushedSeenCache) {
            this.prts$pushedSeenCache = false;
            IdentityHashMap<Entity, Float> prev = this.prts$prevSeenCache;
            this.prts$prevSeenCache = null;
            if (prev != null) {
                PRTS_SEEN_CACHE.set(prev);
            } else {
                PRTS_SEEN_CACHE.remove();
            }
        }
    }

    @Inject(method = "getSeenPercent", at = @At("HEAD"), cancellable = true, require = 1)
    private static void prts$fastGetSeenPercent(Vec3 origin, Entity entity, CallbackInfoReturnable<Float> cir) {
        if (!KernelSettings.explosionFast()) {
            return;
        }
        IdentityHashMap<Entity, Float> cache = PRTS_SEEN_CACHE.get();
        if (cache != null) {
            Float hit = cache.get(entity);
            if (hit != null) {
                cir.setReturnValue(hit);
                return;
            }
        }
        Level lvl = entity.level();
        if (lvl == null) {
            return;
        }
        BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();
        ChunkAccess[] chunkSlot = new ChunkAccess[1];
        int[] chunkCoords = new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE};
        float seen = prts$computeSeenPercentFast(lvl, origin, entity, scratchPos, chunkSlot, chunkCoords, false);
        if (seen >= 0.0F) {
            if (cache != null) {
                cache.put(entity, seen);
            }
            cir.setReturnValue(seen);
        }
    }

    @Unique
    private static float prts$computeSeenPercentFast(
            Level lvl,
            Vec3 origin,
            Entity entity,
            BlockPos.MutableBlockPos pos,
            ChunkAccess[] chunkSlot,
            int[] chunkCoords,
            boolean workerThread) {
        AABB box = entity.getBoundingBox();
        double dx = 1.0D / ((box.maxX - box.minX) * 2.0D + 1.0D);
        double dy = 1.0D / ((box.maxY - box.minY) * 2.0D + 1.0D);
        double dz = 1.0D / ((box.maxZ - box.minZ) * 2.0D + 1.0D);
        double xOff = (1.0D - Math.floor(1.0D / dx) * dx) / 2.0D;
        double zOff = (1.0D - Math.floor(1.0D / dz) * dz) / 2.0D;
        if (dx < 0.0D || dy < 0.0D || dz < 0.0D) {
            return 0.0F;
        }
        int minY = lvl.getMinBuildHeight();
        int maxY = lvl.getMaxBuildHeight();
        boolean isServer = lvl instanceof ServerLevel;
        ServerLevel serverLvl = isServer ? (ServerLevel) lvl : null;
        CollisionContext[] ctxRef = new CollisionContext[1];
        Vec3[] fromRef = new Vec3[1];
        boolean[] abortToMain = new boolean[1];
        double[] samplePt = new double[3];
        ExplosionFastMath.VoxelOccluder occluder = (bx, by, bz) -> {
            if (by < minY || by >= maxY) {
                return false;
            }
            int cx = bx >> 4;
            int cz = bz >> 4;
            ChunkAccess chunk = chunkSlot[0];
            if (cx != chunkCoords[0] || cz != chunkCoords[1] || chunk == null) {
                if (workerThread && isServer) {
                    ChunkHolder holder = ((PrtsChunkMapAccessor) (Object) serverLvl.getChunkSource().chunkMap)
                        .prts$visibleChunk(ChunkPos.asLong(cx, cz));
                    chunk = holder == null ? null : holder.getChunkIfPresent(ChunkStatus.FULL);
                    if (chunk == null) {
                        abortToMain[0] = true;
                        return true;
                    }
                } else {
                    chunk = lvl.getChunk(cx, cz);
                }
                chunkSlot[0] = chunk;
                chunkCoords[0] = cx;
                chunkCoords[1] = cz;
            }
            pos.set(bx, by, bz);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) {
                return false;
            }
            if (state.isCollisionShapeFullBlock(lvl, pos)) {
                return true;
            }
            if (ctxRef[0] == null) {
                ctxRef[0] = CollisionContext.of(entity);
            }
            VoxelShape shape = state.getCollisionShape(lvl, pos, ctxRef[0]);
            if (shape.isEmpty()) {
                return false;
            }
            Vec3 from = fromRef[0];
            if (from == null) {
                from = new Vec3(samplePt[0], samplePt[1], samplePt[2]);
                fromRef[0] = from;
            }
            return shape.clip(from, origin, pos) != null;
        };
        int visible = 0;
        int total = 0;
        for (double a = 0.0D; a <= 1.0D; a += dx) {
            double px = Mth.lerp(a, box.minX, box.maxX) + xOff;
            samplePt[0] = px;
            for (double b = 0.0D; b <= 1.0D; b += dy) {
                double py = Mth.lerp(b, box.minY, box.maxY);
                samplePt[1] = py;
                for (double c = 0.0D; c <= 1.0D; c += dz) {
                    double pz = Mth.lerp(c, box.minZ, box.maxZ) + zOff;
                    samplePt[2] = pz;
                    fromRef[0] = null;
                    abortToMain[0] = false;
                    boolean occluded = ExplosionFastMath.isRayOccluded(
                        px, py, pz, origin.x, origin.y, origin.z, occluder);
                    if (abortToMain[0]) {
                        return -1.0F;
                    }
                    if (!occluded) {
                        visible++;
                    }
                    total++;
                }
            }
        }
        return (float) visible / (float) total;
    }
}
