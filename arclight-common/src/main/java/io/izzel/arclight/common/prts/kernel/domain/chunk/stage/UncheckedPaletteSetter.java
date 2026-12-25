/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

import net.minecraft.world.level.chunk.PalettedContainer;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;

/** Unchecked palette write and lock-free snapshot read contract for {@code PalettedContainer}. */
public interface UncheckedPaletteSetter<T> {

    void prts$setUnchecked(int x, int y, int z, T value);

    default long prts$seqStamp() {
        return 0L;
    }

    /** Direct read bridge implemented by {@code PalettedContainer$Data}. */
    interface PaletteDataAccess<T> {
        T prts$getAt(int index);
    }

    static VarHandle resolveDataHandle(MethodHandles.Lookup targetLookup) {
        try {
            Field fallback = null;
            for (Field f : PalettedContainer.class.getDeclaredFields()) {
                if ("data".equals(f.getName())) {
                    return targetLookup.unreflectVarHandle(f);
                }
                if (f.getType().getName().endsWith("$Data")) {
                    fallback = f;
                }
            }
            if (fallback != null) {
                return targetLookup.unreflectVarHandle(fallback);
            }
            throw new IllegalStateException("PalettedContainer.data field not found");
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
