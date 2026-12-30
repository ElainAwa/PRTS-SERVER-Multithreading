/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Guards DimensionDataStorage cache mutations and saves while serving populated SavedData lookups
 * lock-free from a companion ConcurrentHashMap (kept coherent across get/computeIfAbsent/set). */
@Mixin(DimensionDataStorage.class)
public abstract class PrtsDimensionDataStorageMixin {

    @Shadow @Final public Map<String, SavedData> cache;

    @Unique
    private final ConcurrentHashMap<String, SavedData> prts$fastCache = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "computeIfAbsent(Lnet/minecraft/world/level/saveddata/SavedData$Factory;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;")
    private <T extends SavedData> T prts$syncComputeIfAbsent(SavedData.Factory<T> factory, String name,
                                                             Operation<T> original) {
        if (name != null) {
            SavedData hit = this.prts$fastCache.get(name);
            if (hit != null) {
                return (T) hit;
            }
        }
        synchronized (this.cache) {
            T result = original.call(factory, name);
            if (name != null && result != null) {
                this.prts$fastCache.put(name, result);
            }
            return result;
        }
    }

    @SuppressWarnings("unchecked")
    @WrapMethod(method = "get(Lnet/minecraft/world/level/saveddata/SavedData$Factory;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;")
    @Nullable
    private <T extends SavedData> T prts$syncGet(SavedData.Factory<T> factory, String name,
                                                 Operation<T> original) {
        if (name != null) {
            SavedData hit = this.prts$fastCache.get(name);
            if (hit != null) {
                return (T) hit;
            }
        }
        synchronized (this.cache) {
            T result = original.call(factory, name);
            if (name != null && result != null) {
                this.prts$fastCache.put(name, result);
            }
            return result;
        }
    }

    @WrapMethod(method = "set(Ljava/lang/String;Lnet/minecraft/world/level/saveddata/SavedData;)V")
    private void prts$syncSet(String name, SavedData data, Operation<Void> original) {
        synchronized (this.cache) {
            original.call(name, data);
            if (name != null) {
                if (data == null) {
                    this.prts$fastCache.remove(name);
                } else {
                    this.prts$fastCache.put(name, data);
                }
            }
        }
    }

    @WrapMethod(method = "save()V")
    private void prts$syncSave(Operation<Void> original) {
        synchronized (this.cache) {
            original.call();
        }
    }
}
