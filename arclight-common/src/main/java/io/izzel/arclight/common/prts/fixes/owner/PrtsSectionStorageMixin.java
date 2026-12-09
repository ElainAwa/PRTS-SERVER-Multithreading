/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.common.prts.support.PrtsConcurrentLongCollections;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Replaces SectionStorage's unsynchronized Long2ObjectOpenHashMap with a concurrent map so parallel
 * worker POI queries perform lock-free cache hits while serializing cold column loads and dirty-set
 * mutations to prevent concurrent rehash corruption. */
@Mixin(SectionStorage.class)
public abstract class PrtsSectionStorageMixin<R> {

    @Shadow
    @Final
    @Mutable
    private Long2ObjectMap<Optional<R>> storage;

    @Shadow
    @Final
    protected LevelHeightAccessor levelHeightAccessor;

    @Unique
    private final Object prts$ioLock = new Object();

    @Inject(method = "<init>", at = @At("TAIL"))
    private void prts$useConcurrentStorage(CallbackInfo ci) {
        this.storage = PrtsConcurrentLongCollections.newConcurrentLong2ObjectMap(256);
    }

    @WrapMethod(method = "readColumn(Lnet/minecraft/world/level/ChunkPos;)V")
    private void prts$syncReadColumn(ChunkPos pos, Operation<Void> original) {
        synchronized (this.prts$ioLock) {
            int minY = this.levelHeightAccessor.getMinSection();
            int maxY = this.levelHeightAccessor.getMaxSection();
            if (minY < maxY
                && this.storage.get(SectionPos.asLong(pos.x, minY, pos.z)) != null
                && this.storage.get(SectionPos.asLong(pos.x, maxY - 1, pos.z)) != null) {
                return;
            }
            original.call(pos);
        }
    }

    @WrapMethod(method = "getOrCreate")
    private R prts$syncGetOrCreate(long key, Operation<R> original) {
        synchronized (this.prts$ioLock) {
            return original.call(key);
        }
    }

    @WrapMethod(method = "setDirty")
    private void prts$syncSetDirty(long key, Operation<Void> original) {
        synchronized (this.prts$ioLock) {
            original.call(key);
        }
    }

    @WrapMethod(method = "tick")
    private void prts$syncTick(BooleanSupplier hasTime, Operation<Void> original) {
        synchronized (this.prts$ioLock) {
            original.call(hasTime);
        }
    }

    @WrapMethod(method = "hasWork")
    private boolean prts$syncHasWork(Operation<Boolean> original) {
        synchronized (this.prts$ioLock) {
            return original.call();
        }
    }

    @WrapMethod(method = "flush")
    private void prts$syncFlush(ChunkPos pos, Operation<Void> original) {
        synchronized (this.prts$ioLock) {
            original.call(pos);
        }
    }
}
