/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.owner;

import io.izzel.arclight.common.prts.kernel.domain.entity.owner.OwnerBodyMarker;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.function.Supplier;

@Mixin(Level.class)
public abstract class PrtsOwnerProfilerMixin {

    @Shadow
    @Final
    private Supplier<ProfilerFiller> profiler;

    /** @author PRTS
     * @reason Return InactiveProfiler on active owner workers; keep host supplier otherwise. */
    @Overwrite
    public ProfilerFiller getProfiler() {
        return OwnerBodyMarker.active() ? InactiveProfiler.INSTANCE : this.profiler.get();
    }
}
