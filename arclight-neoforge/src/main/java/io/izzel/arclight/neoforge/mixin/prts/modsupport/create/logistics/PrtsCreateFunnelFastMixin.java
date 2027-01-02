/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.kernel.domain.entity.owner.MacroRegionEntitySlice;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.ref.WeakReference;
import java.util.List;

/** Skips client-only flap chaser ticking on server funnels and caches determineCurrentMode() while
 * validating below-belt reference and speed so clutch/gearshift flips invalidate immediately. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.logistics.funnel.FunnelBlockEntity", remap = false)
public abstract class PrtsCreateFunnelFastMixin extends BlockEntity {

    @Unique
    private static final Object prts$initLock = new Object();

    @Unique
    private static volatile boolean prts$handlesResolved;
    @Unique
    private static volatile Class<?> prts$beltFunnelBlockClass;
    @Unique
    private static volatile Class<?> prts$beltBlockEntityClass;
    @Unique
    private static volatile Property<?> prts$beltFunnelShapeProp;
    @Unique
    private static volatile MethodHandle prts$beltGetSpeedHandle;

    @Unique
    private BlockState prts$cachedModeState;
    @Unique
    private Object prts$cachedMode;
    @Unique
    private boolean prts$beltDependent;
    @Unique
    private WeakReference<BlockEntity> prts$cachedBelt;
    @Unique
    private BlockState prts$cachedBeltState;
    @Unique
    private float prts$cachedBeltSpeed;

    protected PrtsCreateFunnelFastMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @WrapOperation(
        method = "tick()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/createmod/catnip/animation/LerpedFloat;tickChaser()V"),
        remap = false)
    private void prts$skipServerFlapChaser(@Coerce Object flap, Operation<Void> original) {
        if (KernelSettings.modParallelFast() && this.level != null && !this.level.isClientSide) {
            return;
        }
        original.call(flap);
    }

    @WrapOperation(
        method = "activateExtractor()V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"),
        remap = false)
    private List<Entity> prts$scanOverflowViaEntitySlice(
        Level level, Entity exclude, AABB area, Operation<List<Entity>> original) {
        if (KernelSettings.modParallelFast() && exclude == null && level instanceof ServerLevel serverLevel) {
            return MacroRegionEntitySlice.queryEntities(serverLevel, area);
        }
        return original.call(level, exclude, area);
    }

    @Inject(
        method = "determineCurrentMode()Lcom/simibubi/create/content/logistics/funnel/FunnelBlockEntity$Mode;",
        at = @At("HEAD"),
        cancellable = true,
        remap = false)
    private void prts$fastCachedMode(CallbackInfoReturnable<Object> cir) {
        if (!KernelSettings.modParallelFast() || this.level == null || this.level.isClientSide) {
            return;
        }
        BlockState state = this.getBlockState();
        if (state == this.prts$cachedModeState && this.prts$cachedMode != null) {
            if (!this.prts$beltDependent) {
                cir.setReturnValue(this.prts$cachedMode);
                return;
            }
            WeakReference<BlockEntity> ref = this.prts$cachedBelt;
            BlockEntity belt = ref != null ? ref.get() : null;
            if (belt != null && !belt.isRemoved() && belt.getBlockState() == this.prts$cachedBeltState) {
                float speed = prts$readBeltSpeed(belt);
                if (!Float.isNaN(speed) && Float.compare(speed, this.prts$cachedBeltSpeed) == 0) {
                    cir.setReturnValue(this.prts$cachedMode);
                }
            }
        }
    }

    @Inject(
        method = "determineCurrentMode()Lcom/simibubi/create/content/logistics/funnel/FunnelBlockEntity$Mode;",
        at = @At("RETURN"),
        remap = false)
    private void prts$storeCachedMode(CallbackInfoReturnable<Object> cir) {
        if (!KernelSettings.modParallelFast() || this.level == null || this.level.isClientSide) {
            return;
        }
        Object mode = cir.getReturnValue();
        if (mode == null) {
            return;
        }
        BlockState state = this.getBlockState();
        prts$ensureHandles(state.getBlock().getClass().getClassLoader());
        boolean dynamicBelt = prts$isDynamicBeltFunnel(state);
        this.prts$beltDependent = dynamicBelt;
        if (dynamicBelt) {
            BlockEntity below = this.level.getBlockEntity(this.worldPosition.below());
            Class<?> beltBeClass = prts$beltBlockEntityClass;
            if (below != null && !below.isRemoved() && beltBeClass != null && beltBeClass.isInstance(below)) {
                float speed = prts$readBeltSpeed(below);
                if (!Float.isNaN(speed)) {
                    this.prts$cachedBelt = new WeakReference<>(below);
                    this.prts$cachedBeltState = below.getBlockState();
                    this.prts$cachedBeltSpeed = speed;
                } else {
                    this.prts$cachedBelt = null;
                    this.prts$cachedBeltState = null;
                }
            } else {
                this.prts$cachedBelt = null;
                this.prts$cachedBeltState = null;
            }
        } else {
            this.prts$cachedBelt = null;
            this.prts$cachedBeltState = null;
        }
        this.prts$cachedModeState = state;
        this.prts$cachedMode = mode;
    }

    @Unique
    private static boolean prts$isDynamicBeltFunnel(BlockState state) {
        Class<?> beltFunnelClass = prts$beltFunnelBlockClass;
        Block block = state.getBlock();
        if (beltFunnelClass == null || !beltFunnelClass.isInstance(block)) {
            return false;
        }
        Property<?> shapeProp = prts$beltFunnelShapeProp;
        if (shapeProp == null || !state.hasProperty(shapeProp)) {
            return true;
        }
        Object shapeVal = state.getValue(shapeProp);
        if (shapeVal instanceof Enum<?> e) {
            String name = e.name();
            if ("PULLING".equals(name) || "PUSHING".equals(name)) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private static void prts$ensureHandles(ClassLoader loader) {
        if (prts$handlesResolved) {
            return;
        }
        synchronized (prts$initLock) {
            if (prts$handlesResolved) {
                return;
            }
            try {
                Class<?> beltFunnel = Class.forName(
                    "com.simibubi.create.content.logistics.funnel.BeltFunnelBlock", false, loader);
                prts$beltFunnelBlockClass = beltFunnel;
                Object prop = beltFunnel.getField("SHAPE").get(null);
                if (prop instanceof Property<?> p) {
                    prts$beltFunnelShapeProp = p;
                }
                Class<?> beltBe = Class.forName(
                    "com.simibubi.create.content.kinetics.belt.BeltBlockEntity", false, loader);
                prts$beltBlockEntityClass = beltBe;
                prts$beltGetSpeedHandle = MethodHandles.lookup().unreflect(beltBe.getMethod("getSpeed"));
            } catch (Throwable ignored) {
                prts$beltFunnelBlockClass = null;
                prts$beltBlockEntityClass = null;
                prts$beltFunnelShapeProp = null;
                prts$beltGetSpeedHandle = null;
            } finally {
                prts$handlesResolved = true;
            }
        }
    }

    @Unique
    private static float prts$readBeltSpeed(BlockEntity belt) {
        MethodHandle handle = prts$beltGetSpeedHandle;
        if (handle == null) {
            return Float.NaN;
        }
        try {
            return (float) handle.invoke(belt);
        } catch (Throwable ignored) {
            return Float.NaN;
        }
    }
}
