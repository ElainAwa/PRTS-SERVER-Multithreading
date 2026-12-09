/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import io.izzel.arclight.common.prts.kernel.domain.tick.MultiWorldTickRuntime;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** Runs world-local scheduled-tick and chunk-source phases concurrently across active ServerLevels
 * and skips duplicate execution when the sequential ServerLevel.tick body visits the same tick. */
@Mixin(ServerLevel.class)
public abstract class PrtsMultiWorldServerLevelMixin implements MultiWorldTickRuntime.WorldTickBridge {

    @Shadow
    @Final
    private LevelTicks<Block> blockTicks;

    @Shadow
    @Final
    private LevelTicks<Fluid> fluidTicks;

    @Shadow
    @Final
    private ServerChunkCache chunkSource;

    @Shadow
    @Final
    private boolean tickTime;

    @Shadow
    @Final
    EntityTickList entityTickList;

    @Shadow
    @Final
    private ObjectLinkedOpenHashSet<BlockEventData> blockEvents;

    @Shadow
    protected abstract void tickTime();

    @Shadow
    private boolean shouldDiscardEntity(Entity entity) {
        throw new AssertionError();
    }

    @Shadow
    private void tickBlock(BlockPos pos, Block block) {
        throw new AssertionError();
    }

    @Shadow
    private void tickFluid(BlockPos pos, Fluid fluid) {
        throw new AssertionError();
    }

    @Unique
    private final long prts$worldIncarnation = MultiWorldTickRuntime.nextWorldIncarnation();

    @Unique
    private int prts$clockTickedAt = Integer.MIN_VALUE;

    @Unique
    private int prts$worldCoreDoneAt = Integer.MIN_VALUE;

    @Unique
    private int prts$activationDoneAt = Integer.MIN_VALUE;

    @Unique
    private volatile java.util.concurrent.CompletableFuture<Void> prts$pendingFluidFuture;

    @Unique
    private volatile Throwable prts$pendingFluidFailure;

    @Unique
    private volatile boolean prts$asyncFluidActive;

    @Unique
    private final java.util.concurrent.ConcurrentLinkedQueue<Runnable> prts$pendingFluidActions =
        new java.util.concurrent.ConcurrentLinkedQueue<>();

    @Override
    public boolean prts$hasPendingFluid() {
        return this.prts$pendingFluidFuture != null;
    }

    @Override
    public boolean prts$tryDeferAsyncFluidAction(Runnable action) {
        if (!this.prts$asyncFluidActive || action == null) {
            return false;
        }
        this.prts$pendingFluidActions.add(action);
        return true;
    }

    @Override
    public void prts$joinPendingFluid() {
        java.util.concurrent.CompletableFuture<Void> f = this.prts$pendingFluidFuture;
        if (f == null) {
            return;
        }
        this.prts$pendingFluidFuture = null;
        net.minecraft.server.MinecraftServer server = ((ServerLevel) (Object) this).getServer();
        boolean onHost = server != null && Thread.currentThread() == server.getRunningThread();
        int spins = 0;
        while (!f.isDone()) {
            boolean served = io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
                .serviceFor(this.chunkSource);
            if (onHost) {
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
                io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                    .drainWorkerSupportQueue(server);
            }
            if (!f.isDone()) {
                if (served || ++spins < 32) {
                    Thread.onSpinWait();
                } else {
                    java.util.concurrent.locks.LockSupport.parkNanos(25_000L);
                }
            }
        }
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerReadDemand
            .serviceFor(this.chunkSource);
        if (onHost) {
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerHostEventDispatch.service();
            io.izzel.arclight.common.prts.kernel.domain.entity.owner.ServerThreadOwnerPhase
                .drainWorkerSupportQueue(server);
        }
        f.join();
        this.prts$asyncFluidActive = false;
        if (onHost && !this.prts$pendingFluidActions.isEmpty()) {
            Runnable r;
            while ((r = this.prts$pendingFluidActions.poll()) != null) {
                r.run();
            }
        }
        Throwable fail = this.prts$pendingFluidFailure;
        if (fail != null) {
            this.prts$pendingFluidFailure = null;
            if (fail instanceof RuntimeException re) {
                throw re;
            }
            if (fail instanceof Error err) {
                throw err;
            }
            throw new RuntimeException(fail);
        }
    }

    @Override
    public long prts$worldIncarnation() {
        return this.prts$worldIncarnation;
    }

    @Override
    public boolean prts$activationAlreadyDone(int serverTick) {
        return this.prts$activationDoneAt == serverTick;
    }

    @Override
    public void prts$advanceClockIfOwner(int serverTick) {
        if (this.tickTime) {
            this.tickTime();
            this.prts$clockTickedAt = serverTick;
        }
    }

    @Override
    public void prts$runParallelWorldCore(BooleanSupplier hasTimeLeft, int serverTick, int activeWorldCount) {
        ServerLevel self = (ServerLevel) (Object) this;
        if ((Object) this.blockTicks instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.LevelTicksOwnerBridge b) {
            b.prts$bindOwner(self, false);
        }
        if ((Object) this.fluidTicks instanceof io.izzel.arclight.common.prts.kernel.domain.tick.TickParallelRuntime.LevelTicksOwnerBridge f) {
            f.prts$bindOwner(self, true);
        }
        io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool pool =
            io.izzel.arclight.common.prts.kernel.SharedRuntime.shared().pool();
        boolean runActivation = io.izzel.arclight.i18n.ArclightConfig.spec()
            .getOptimization().useActivationAndTrackingRange();
        java.util.concurrent.CompletableFuture<Void> activationFuture = null;
        if (runActivation && pool != null && pool.accepting() && pool.count() >= 4
            && activeWorldCount * 3 + 2 <= pool.count()) {
            String actWorldId = self.dimension().location().toString();
            io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.GenericHandle ah =
                pool.submitGeneric(ignored -> {
                    boolean enteredPermit = !io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.authorized();
                    boolean enteredBody = !io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.active();
                    if (enteredPermit) {
                        io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.enter(actWorldId);
                        io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.bindLease("world-tick:" + actWorldId);
                    }
                    if (enteredBody) {
                        io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.enter();
                    }
                    try {
                        org.spigotmc.ActivationRange.activateEntities(self);
                    } finally {
                        if (enteredBody) {
                            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.exit();
                        }
                        if (enteredPermit) {
                            io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.exit();
                        }
                    }
                }, new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
                        @Override
                        public boolean cancelled() {
                            return false;
                        }

                        @Override
                        public boolean cancel() {
                            return false;
                        }
                    });
            if (ah != null) {
                activationFuture = ah.future();
            }
        }
        if (self.tickRateManager().runsNormally() && !self.isDebug()) {
            long gameTime = self.getGameTime();
            this.blockTicks.tick(gameTime, 65536, this::tickBlock);
            boolean canAsyncFluid = pool != null && pool.accepting() && pool.count() >= 8
                && activeWorldCount * 3 + 2 <= pool.count();
            boolean launchedAsyncFluid = false;
            if (canAsyncFluid) {
                String worldId = self.dimension().location().toString();
                this.prts$pendingFluidFailure = null;
                this.prts$asyncFluidActive = true;
                io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.GenericHandle fh =
                    pool.submitHighPriorityGeneric(ignored -> {
                        io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread wt =
                            Thread.currentThread() instanceof io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.PrtsWorkerThread t
                                ? t : null;
                        boolean priorDemand = wt != null && wt.chunkDemandActive;
                        boolean enteredPermit = !io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.authorized();
                        boolean enteredBody = !io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.active();
                        if (enteredPermit) {
                            io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.enter(worldId);
                            io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.bindLease("fluid-overlap:" + worldId);
                        }
                        if (enteredBody) {
                            io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.enter();
                        }
                        if (wt != null) {
                            wt.chunkDemandActive = true;
                        }
                        try {
                            this.fluidTicks.tick(gameTime, 65536, this::tickFluid);
                        } catch (Throwable thrown) {
                            this.prts$pendingFluidFailure = thrown;
                        } finally {
                            if (wt != null) {
                                wt.chunkDemandActive = priorDemand;
                                wt.clearChunkCache();
                            }
                            if (enteredBody) {
                                io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker.exit();
                            }
                            if (enteredPermit) {
                                io.izzel.arclight.common.prts.kernel.auth.OwnerUnitPermit.exit();
                            }
                        }
                    }, new io.izzel.arclight.common.prts.kernel.generic.GenericCancel() {
                        @Override
                        public boolean cancelled() {
                            return false;
                        }

                        @Override
                        public boolean cancel() {
                            return false;
                        }
                    });
                if (fh != null) {
                    this.prts$pendingFluidFuture = fh.future();
                    launchedAsyncFluid = true;
                } else {
                    this.prts$asyncFluidActive = false;
                }
            }
            if (!launchedAsyncFluid) {
                this.fluidTicks.tick(gameTime, 65536, this::tickFluid);
            }
        }
        try {
            this.chunkSource.tick(hasTimeLeft, true);
        } finally {
            this.prts$joinPendingFluid();
        }
        if (runActivation) {
            if (activationFuture != null) {
                io.izzel.arclight.common.prts.kernel.dispatch.WorkerPool.awaitFuture(activationFuture);
            } else {
                org.spigotmc.ActivationRange.activateEntities(self);
            }
            this.prts$activationDoneAt = serverTick;
        }
        this.prts$worldCoreDoneAt = serverTick;
    }

    @Override
    public void prts$runParallelEntitiesOffHost(int serverTick) {
        if (!this.blockEvents.isEmpty()
            || !io.izzel.arclight.common.prts.kernel.domain.entity.EntityDueCapture.armed()) {
            return;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        io.izzel.arclight.common.prts.kernel.domain.entity.owner.RegionEntityBatchRuntime
            .prepareOffHostWave(self, this.entityTickList, this::shouldDiscardEntity, serverTick);
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void prts$awaitMultiWorldCoreBeforeTick(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
        MultiWorldTickRuntime.awaitWorldIfActive((ServerLevel) (Object) this);
        if (!this.prts$pendingFluidActions.isEmpty()) {
            Runnable r;
            while ((r = this.prts$pendingFluidActions.poll()) != null) {
                r.run();
            }
        }
    }

    @Redirect(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;tickTime()V"))
    private void prts$skipAlreadyAdvancedClock(ServerLevel instance) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$clockTickedAt == self.getServer().getTickCount()) {
            return;
        }
        this.tickTime();
    }

    @Redirect(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"))
    private <T> void prts$skipAlreadyTickedLevelTicks(LevelTicks<T> queue, long gameTime,
                                                      int maxTicks, BiConsumer<BlockPos, T> ticker) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$worldCoreDoneAt == self.getServer().getTickCount()) {
            return;
        }
        queue.tick(gameTime, maxTicks, ticker);
    }

    @Redirect(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"))
    private void prts$skipAlreadyTickedChunkSource(ServerChunkCache source,
                                                   BooleanSupplier hasTimeLeft, boolean tickChunks) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (this.prts$worldCoreDoneAt == self.getServer().getTickCount()) {
            return;
        }
        source.tick(hasTimeLeft, tickChunks);
    }
}
