/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.util.Map;

/** Short-circuits steady-state server ticks for exact whitelisted passive Create relays
 * (SimpleKineticBlockEntity, GearboxBlockEntity, BracketedKineticBlockEntity) while preserving
 * initialization, lazyTick cadence, validationCountdown, flicker decay, and networkDirty sync. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntity", remap = false)
public abstract class PrtsCreatePassiveKineticFastMixin extends BlockEntity {

    @Unique
    private static final Object PRTS_INIT_LOCK = new Object();

    @Unique
    private static final String BRACKETED_BEHAVIOUR =
        "com.simibubi.create.content.decoration.bracket.BracketedBlockEntityBehaviour";

    @Unique
    private static volatile boolean prts$smartFieldsResolved;
    @Unique
    private static volatile Field prts$initializedField;
    @Unique
    private static volatile Field prts$lazyTickRateField;
    @Unique
    private static volatile Field prts$lazyTickCounterField;
    @Unique
    private static volatile Field prts$behavioursField;

    @Shadow(remap = false)
    public boolean updateSpeed;
    @Shadow(remap = false)
    public boolean networkDirty;
    @Shadow(remap = false)
    public int preventSpeedUpdate;
    @Shadow(remap = false)
    private int flickerTally;
    @Shadow(remap = false)
    private int validationCountdown;

    @Unique
    private final boolean prts$isExactPassive = PrtsModConcurrency.isExactPassiveCreateKinetic(this.getClass());
    @Unique
    private boolean prts$behaviourCheckDone;
    @Unique
    private boolean prts$onlyPassiveBehaviours;

    protected PrtsCreatePassiveKineticFastMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastSteadyStatePassiveTick(CallbackInfo ci) {
        if (!this.prts$isExactPassive || !KernelSettings.modParallel()) {
            return;
        }
        if (this.level == null || this.level.isClientSide) {
            return;
        }
        if (this.updateSpeed || this.networkDirty || this.flickerTally > 0 || this.preventSpeedUpdate != 0) {
            return;
        }
        if (this.validationCountdown <= 0) {
            return;
        }
        prts$ensureSmartFields(this.getClass());
        Field fInit = prts$initializedField;
        Field fLazyRate = prts$lazyTickRateField;
        Field fLazyCounter = prts$lazyTickCounterField;
        Field fBehaviours = prts$behavioursField;
        if (fInit == null || fLazyRate == null || fLazyCounter == null || fBehaviours == null) {
            return;
        }
        try {
            if (!fInit.getBoolean(this)) {
                return;
            }
            if (!this.prts$behaviourCheckDone) {
                this.prts$onlyPassiveBehaviours = prts$areBehavioursPassiveOnly(fBehaviours.get(this));
                this.prts$behaviourCheckDone = true;
            }
            if (!this.prts$onlyPassiveBehaviours) {
                return;
            }
            int lazyCounter = fLazyCounter.getInt(this);
            if (lazyCounter <= 0) {
                return;
            }
            fLazyCounter.setInt(this, lazyCounter - 1);
            this.validationCountdown--;
            ci.cancel();
        } catch (IllegalAccessException ignored) {
            // Fall through to full vanilla tick on reflection error.
        }
    }

    @Unique
    private static boolean prts$areBehavioursPassiveOnly(Object rawMap) {
        if (!(rawMap instanceof Map<?, ?> map)) {
            return false;
        }
        if (map.isEmpty()) {
            return true;
        }
        for (Object behaviour : map.values()) {
            if (behaviour == null || !BRACKETED_BEHAVIOUR.equals(behaviour.getClass().getName())) {
                return false;
            }
        }
        return true;
    }

    @Unique
    private static void prts$ensureSmartFields(Class<?> ownerClass) {
        if (prts$smartFieldsResolved) {
            return;
        }
        synchronized (PRTS_INIT_LOCK) {
            if (prts$smartFieldsResolved) {
                return;
            }
            try {
                Class<?> smartClass = Class.forName(
                    "com.simibubi.create.foundation.blockEntity.SmartBlockEntity",
                    false,
                    ownerClass.getClassLoader()
                );
                Field init = smartClass.getDeclaredField("initialized");
                init.setAccessible(true);
                Field rate = smartClass.getDeclaredField("lazyTickRate");
                rate.setAccessible(true);
                Field counter = smartClass.getDeclaredField("lazyTickCounter");
                counter.setAccessible(true);
                Field behav = smartClass.getDeclaredField("behaviours");
                behav.setAccessible(true);
                prts$initializedField = init;
                prts$lazyTickRateField = rate;
                prts$lazyTickCounterField = counter;
                prts$behavioursField = behav;
            } catch (Throwable ignored) {
                prts$initializedField = null;
            } finally {
                prts$smartFieldsResolved = true;
            }
        }
    }
}
