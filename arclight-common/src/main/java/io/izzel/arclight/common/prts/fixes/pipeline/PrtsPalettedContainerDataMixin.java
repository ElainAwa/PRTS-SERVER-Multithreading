/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import io.izzel.arclight.common.prts.kernel.domain.chunk.stage.UncheckedPaletteSetter;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.Palette;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Exposes single-snapshot indexed reads on {@code PalettedContainer$Data} for lock-free fast lookups. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "net.minecraft.world.level.chunk.PalettedContainer$Data")
public abstract class PrtsPalettedContainerDataMixin<T> implements UncheckedPaletteSetter.PaletteDataAccess<T> {

    @Shadow
    @Final
    private BitStorage storage;

    @Shadow
    @Final
    private Palette<T> palette;

    @Override
    public T prts$getAt(int index) {
        return this.palette.valueFor(this.storage.get(index));
    }
}
