/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.UncheckedPaletteSetter;
import net.minecraft.core.IdMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.chunk.MissingPaletteEntryException;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * Serializes {@link PalettedContainer} mutators and serialization entry points with a per-section
 * monitor outside {@code acquire()} so palette updates and {@code pack()} never tear or trip
 * {@code ThreadingDetector}, while keeping hot {@link PalettedContainer#get(int)} reads lock-free.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PalettedContainer.class)
public abstract class PrtsPalettedContainerFastMixin<T> implements UncheckedPaletteSetter<T> {

    @Unique
    private static final VarHandle PRTS$DATA_HANDLE =
        UncheckedPaletteSetter.resolveDataHandle(MethodHandles.lookup());

    @Shadow
    @Final
    private PalettedContainer.Strategy strategy;

    @Shadow
    private void set(int index, T value) {
        throw new AssertionError();
    }

    @Unique
    private volatile long prts$seqStamp;

    @Override
    public void prts$setUnchecked(int x, int y, int z, T value) {
        synchronized (this) {
            this.set(this.strategy.getIndex(x, y, z), value);
        }
    }

    @Override
    public long prts$seqStamp() {
        return this.prts$seqStamp;
    }

    @WrapMethod(method = "getAndSet(IIILjava/lang/Object;)Ljava/lang/Object;")
    private T prts$syncGetAndSet(int x, int y, int z, T value, Operation<T> original) {
        synchronized (this) {
            return original.call(x, y, z, value);
        }
    }

    @WrapMethod(method = "getAndSetUnchecked(IIILjava/lang/Object;)Ljava/lang/Object;")
    private T prts$syncGetAndSetUnchecked(int x, int y, int z, T value, Operation<T> original) {
        synchronized (this) {
            return original.call(x, y, z, value);
        }
    }

    @WrapMethod(method = "set(IIILjava/lang/Object;)V")
    private void prts$syncSet(int x, int y, int z, T value, Operation<Void> original) {
        synchronized (this) {
            original.call(x, y, z, value);
        }
    }

    @WrapMethod(method = "pack(Lnet/minecraft/core/IdMap;Lnet/minecraft/world/level/chunk/PalettedContainer$Strategy;)Lnet/minecraft/world/level/chunk/PalettedContainerRO$PackedData;")
    private PalettedContainerRO.PackedData<T> prts$syncPack(IdMap<T> registry,
                                                            PalettedContainer.Strategy targetStrategy,
                                                            Operation<PalettedContainerRO.PackedData<T>> original) {
        synchronized (this) {
            return original.call(registry, targetStrategy);
        }
    }

    @WrapMethod(method = "write(Lnet/minecraft/network/FriendlyByteBuf;)V")
    private void prts$syncWrite(FriendlyByteBuf buf, Operation<Void> original) {
        synchronized (this) {
            original.call(buf);
        }
    }

    @WrapMethod(method = "copy()Lnet/minecraft/world/level/chunk/PalettedContainer;")
    private PalettedContainer<T> prts$syncCopy(Operation<PalettedContainer<T>> original) {
        synchronized (this) {
            return original.call();
        }
    }

    @WrapMethod(method = "onResize(ILjava/lang/Object;)I")
    private int prts$guardResizeWithSeqLock(int bits, T addedValue, Operation<Integer> original) {
        long s = this.prts$seqStamp;
        this.prts$seqStamp = s + 1L;
        try {
            return original.call(bits, addedValue);
        } finally {
            this.prts$seqStamp = s + 2L;
        }
    }

    /** @author PRTS @reason Single volatile Data snapshot read avoids torn palette/storage pairs and wrapper overhead on hot reads. */
    @Overwrite
    @SuppressWarnings("unchecked")
    protected T get(int index) {
        try {
            Object raw = PRTS$DATA_HANDLE.getVolatile((PalettedContainer<?>) (Object) this);
            UncheckedPaletteSetter.PaletteDataAccess<T> d = (UncheckedPaletteSetter.PaletteDataAccess<T>) raw;
            return d.prts$getAt(index);
        } catch (ArrayIndexOutOfBoundsException | MissingPaletteEntryException | NullPointerException ignored) {
            return this.prts$retryGetSlow(index);
        }
    }

    @Unique
    @SuppressWarnings("unchecked")
    private T prts$retryGetSlow(int index) {
        for (int spin = 0; spin < 64; spin++) {
            long s = this.prts$seqStamp;
            if ((s & 1L) != 0L) {
                Thread.onSpinWait();
                continue;
            }
            VarHandle.acquireFence();
            try {
                Object raw = PRTS$DATA_HANDLE.getVolatile((PalettedContainer<?>) (Object) this);
                UncheckedPaletteSetter.PaletteDataAccess<T> d = (UncheckedPaletteSetter.PaletteDataAccess<T>) raw;
                T val = d.prts$getAt(index);
                if (this.prts$seqStamp == s) {
                    return val;
                }
            } catch (ArrayIndexOutOfBoundsException | MissingPaletteEntryException | NullPointerException ignored) {
                Thread.onSpinWait();
            }
        }
        Object raw = PRTS$DATA_HANDLE.getVolatile((PalettedContainer<?>) (Object) this);
        UncheckedPaletteSetter.PaletteDataAccess<T> d = (UncheckedPaletteSetter.PaletteDataAccess<T>) raw;
        return d.prts$getAt(index);
    }
}
