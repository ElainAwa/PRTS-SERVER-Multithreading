/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool;
import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Exposes Level.thread binding for MultiWorldTickRuntime's dedicated world worker phase,
 * installs a lock-free per-worker delegating RandomSource on Level.random when parallel execution
 * is enabled, and serves Level.getChunk(int,int) directly from PrtsWorkerThread's wave-scoped
 * chunk cache without per-call CallbackInfoReturnable allocation. */
@Mixin(Level.class)
public abstract class PrtsLevelThreadBindingMixin implements MultiWorldTickRuntime.LevelThreadBridge {

    @Shadow
    @Final
    @Mutable
    private Thread thread;

    @Shadow
    @Final
    @Mutable
    public RandomSource random;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void prts$installThreadSafeRandom(CallbackInfo ci) {
        if (KernelSettings.entityParallel()) {
            this.random = new PrtsPerThreadRandom(RandomSource.createThreadSafe());
        }
    }

    @Unique
    private static final class PrtsPerThreadRandom implements RandomSource {
        private final RandomSource hostFallback;

        PrtsPerThreadRandom(RandomSource hostFallback) {
            this.hostFallback = hostFallback;
        }

        private RandomSource delegate() {
            if (Thread.currentThread() instanceof WorkerPool.PrtsWorkerThread wt) {
                RandomSource fast = (RandomSource) wt.workerFastRandom;
                if (fast == null) {
                    long seed = System.nanoTime() ^ (wt.threadId() * 0x9E3779B97F4A7C15L);
                    fast = new XoroshiroRandomSource(seed, seed ^ 0xBF58476D1CE4E5B9L);
                    wt.workerFastRandom = fast;
                }
                return fast;
            }
            return this.hostFallback;
        }

        @Override public RandomSource fork() { return delegate().fork(); }
        @Override public PositionalRandomFactory forkPositional() { return delegate().forkPositional(); }
        @Override public void setSeed(long seed) { delegate().setSeed(seed); }
        @Override public int nextInt() { return delegate().nextInt(); }
        @Override public int nextInt(int bound) { return delegate().nextInt(bound); }
        @Override public long nextLong() { return delegate().nextLong(); }
        @Override public boolean nextBoolean() { return delegate().nextBoolean(); }
        @Override public float nextFloat() { return delegate().nextFloat(); }
        @Override public double nextDouble() { return delegate().nextDouble(); }
        @Override public double nextGaussian() { return delegate().nextGaussian(); }
    }

    @WrapMethod(method = "getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;")
    private LevelChunk prts$fastWorkerGetChunk(int chunkX, int chunkZ, Operation<LevelChunk> original) {
        Thread current = Thread.currentThread();
        if (current instanceof WorkerPool.PrtsWorkerThread wt && wt.chunkDemandActive) {
            long key = ChunkPos.asLong(chunkX, chunkZ);
            if (wt.lastLevel == (Object) this && wt.lastLevelChunkPos == key && wt.lastLevelChunk != null) {
                return (LevelChunk) wt.lastLevelChunk;
            }
            Object source = ((Level) (Object) this).getChunkSource();
            Object hit = wt.lookupChunkCache(source, key);
            if (hit instanceof LevelChunk lc) {
                wt.lastLevel = this;
                wt.lastLevelChunkPos = key;
                wt.lastLevelChunk = lc;
                return lc;
            }
            LevelChunk loaded = original.call(chunkX, chunkZ);
            if (loaded != null) {
                wt.lastLevel = this;
                wt.lastLevelChunkPos = key;
                wt.lastLevelChunk = loaded;
                wt.storeChunkCache(source, key, loaded);
            }
            return loaded;
        }
        return original.call(chunkX, chunkZ);
    }

    @Override
    public Thread prts$swapLevelThread(Thread next) {
        Thread prior = this.thread;
        this.thread = next;
        return prior;
    }
}
