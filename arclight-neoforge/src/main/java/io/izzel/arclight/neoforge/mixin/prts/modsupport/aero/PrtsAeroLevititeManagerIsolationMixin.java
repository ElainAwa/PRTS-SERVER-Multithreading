/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.aero;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Isolates LevititeCrystallizerManager.queuedTickers per Level so ticking one dimension never
 * drains and attaches tickers queued for another dimension, and guards static state against
 * concurrent multi-world ticks.
 */
@LoadIfMod(modid = "aeronautics", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "dev.eriksonn.aeronautics.api.levitite_blend_crystallization.LevititeCrystallizerManager", remap = false)
public abstract class PrtsAeroLevititeManagerIsolationMixin {

    @Shadow(remap = false)
    @Mutable
    @Final
    private static Map<LevelAccessor, List<Object>> tickers;

    @Shadow(remap = false)
    @Final
    private static List<Object> queuedTickers;

    @Unique
    private static final Object PRTS_QUEUE_LOCK = new Object();

    @Unique
    private static final ConcurrentHashMap<LevelAccessor, List<Object>> PRTS_QUEUED_BY_LEVEL =
        new ConcurrentHashMap<>();

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$makeTickersConcurrent(CallbackInfo ci) {
        ConcurrentHashMap<LevelAccessor, List<Object>> concurrent = new ConcurrentHashMap<>();
        if (tickers != null) {
            concurrent.putAll(tickers);
        }
        tickers = concurrent;
    }

    @WrapMethod(method = "addTicker", remap = false)
    private static void prts$routeQueuedTickerByLevel(Level level, BlockPos pos, int delay,
                                                      boolean fromSave, boolean force,
                                                      @Coerce Object context, Operation<Void> original) {
        synchronized (PRTS_QUEUE_LOCK) {
            int before = queuedTickers.size();
            original.call(level, pos, delay, fromSave, force, context);
            if (queuedTickers.size() > before) {
                List<Object> bucket = PRTS_QUEUED_BY_LEVEL.computeIfAbsent(level, ignored -> new ArrayList<>());
                for (int i = before; i < queuedTickers.size(); i++) {
                    bucket.add(queuedTickers.get(i));
                }
                queuedTickers.subList(before, queuedTickers.size()).clear();
            }
        }
    }

    @WrapMethod(method = "addQueued(Lnet/minecraft/world/level/Level;)V", remap = false)
    private static void prts$drainOnlyThisLevelsQueue(Level level, Operation<Void> original) {
        synchronized (PRTS_QUEUE_LOCK) {
            List<Object> bucket = PRTS_QUEUED_BY_LEVEL.remove(level);
            if (bucket == null || bucket.isEmpty()) {
                return;
            }
            queuedTickers.addAll(bucket);
            try {
                original.call(level);
            } finally {
                queuedTickers.clear();
            }
        }
    }

    @Inject(method = "clearLevel(Lnet/minecraft/world/level/LevelAccessor;)V", at = @At("RETURN"), remap = false)
    private static void prts$clearQueuedForLevel(LevelAccessor level, CallbackInfo ci) {
        synchronized (PRTS_QUEUE_LOCK) {
            PRTS_QUEUED_BY_LEVEL.remove(level);
        }
    }
}
