/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.tick;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.Map;

/** Guards DimensionDataStorage cache reads, creations, updates, and saves with the cache monitor
 * so multi-dimension mods accessing server.overworld().getDataStorage() concurrently never race. */
@Mixin(DimensionDataStorage.class)
public abstract class PrtsDimensionDataStorageMixin {

    @Shadow @Final public Map<String, SavedData> cache;

    @WrapMethod(method = "computeIfAbsent(Lnet/minecraft/world/level/saveddata/SavedData$Factory;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;")
    private <T extends SavedData> T prts$syncComputeIfAbsent(SavedData.Factory<T> factory, String name,
                                                             Operation<T> original) {
        synchronized (this.cache) {
            return original.call(factory, name);
        }
    }

    @WrapMethod(method = "get(Lnet/minecraft/world/level/saveddata/SavedData$Factory;Ljava/lang/String;)Lnet/minecraft/world/level/saveddata/SavedData;")
    @Nullable
    private <T extends SavedData> T prts$syncGet(SavedData.Factory<T> factory, String name,
                                                 Operation<T> original) {
        synchronized (this.cache) {
            return original.call(factory, name);
        }
    }

    @WrapMethod(method = "set(Ljava/lang/String;Lnet/minecraft/world/level/saveddata/SavedData;)V")
    private void prts$syncSet(String name, SavedData data, Operation<Void> original) {
        synchronized (this.cache) {
            original.call(name, data);
        }
    }

    @WrapMethod(method = "save()V")
    private void prts$syncSave(Operation<Void> original) {
        synchronized (this.cache) {
            original.call();
        }
    }
}
