/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.logistics;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import org.apache.commons.lang3.mutable.MutableInt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Makes Create TickBasedCache lock-free and thread-safe by backing timestamps with
 * ConcurrentHashMap, replacing in-place MutableInt writes with fresh instances, and using
 * concurrent entry removal in cleanUp() so parallel logistics summaries never CME or corrupt. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.utility.TickBasedCache", remap = false)
public abstract class PrtsCreateTickBasedCacheConcurrentMixin {

    @Shadow(remap = false)
    private Map<Object, MutableInt> timestamps;

    @Shadow(remap = false)
    private ConcurrentHashMap<Object, Object> map;

    @Shadow(remap = false)
    private int ticksUntilTimeout;

    @Shadow(remap = false)
    private boolean resetTimerOnAccess;

    @Shadow(remap = false)
    public abstract int ticks();

    @Inject(method = "<init>(IZZ)V", at = @At("RETURN"), remap = false)
    private void prts$useConcurrentTimestamps(
        int ticksUntilTimeout, boolean resetTimerOnAccess, boolean clientSide, CallbackInfo ci) {
        if (!(this.timestamps instanceof ConcurrentHashMap)) {
            this.timestamps = this.timestamps == null
                ? new ConcurrentHashMap<>() : new ConcurrentHashMap<>(this.timestamps);
        }
    }

    @WrapMethod(method = "getIfPresent(Ljava/lang/Object;)Ljava/lang/Object;", remap = false)
    private Object prts$lockFreeGetIfPresent(Object key, Operation<Object> original) {
        if (key == null) {
            return null;
        }
        MutableInt ts = this.timestamps.get(key);
        if (ts == null) {
            return null;
        }
        int now = this.ticks();
        if (ts.intValue() < now - this.ticksUntilTimeout) {
            if (this.timestamps.remove(key, ts)) {
                this.map.remove(key);
            }
            return null;
        }
        if (this.resetTimerOnAccess) {
            this.timestamps.put(key, new MutableInt(now));
        }
        return this.map.get(key);
    }

    @WrapMethod(method = "cleanUp()V", remap = false)
    private void prts$concurrentCleanUp(Operation<Void> original) {
        int now = this.ticks();
        int cutoff = now - this.ticksUntilTimeout;
        this.timestamps.entrySet().removeIf(entry -> {
            MutableInt v = entry.getValue();
            if (v == null || v.intValue() < cutoff) {
                this.map.remove(entry.getKey());
                return true;
            }
            if (this.resetTimerOnAccess) {
                entry.setValue(new MutableInt(now));
            }
            return false;
        });
    }
}
