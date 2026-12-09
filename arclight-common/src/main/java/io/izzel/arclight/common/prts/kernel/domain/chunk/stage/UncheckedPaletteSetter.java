/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.kernel.domain.chunk.stage;

/**
 * Unchecked palette write contract exposed by {@code PalettedContainer} for callers that already hold
 * the owning section lock and recompute section block counters once after bulk population.
 */
public interface UncheckedPaletteSetter<T> {

    /**
     * Writes {@code value} at section-local coordinates without reacquiring the container lock or
     * decoding the previous state from the palette.
     */
    void prts$setUnchecked(int x, int y, int z, T value);
}
