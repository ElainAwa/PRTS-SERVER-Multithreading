/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.UncheckedPaletteSetter;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Exposes an unchecked bulk write entry on {@link PalettedContainer} for noise fill callers that
 * already hold the owning section lock and recompute block counters once per section.
 */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(PalettedContainer.class)
public abstract class PrtsPalettedContainerFastMixin<T> implements UncheckedPaletteSetter<T> {

    @Shadow
    @Final
    private PalettedContainer.Strategy strategy;

    @Shadow
    private void set(int index, T value) {
        throw new AssertionError();
    }

    @Override
    public void prts$setUnchecked(int x, int y, int z, T value) {
        this.set(this.strategy.getIndex(x, y, z), value);
    }
}
