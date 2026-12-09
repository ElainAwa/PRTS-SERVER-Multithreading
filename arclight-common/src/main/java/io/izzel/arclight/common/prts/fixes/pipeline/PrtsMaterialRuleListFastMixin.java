/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;

/** Replaces per-block ImmutableList iterator allocation in {@link MaterialRuleList#calculate}
 * with an indexed loop over the underlying list. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(MaterialRuleList.class)
public abstract class PrtsMaterialRuleListFastMixin {

    @Shadow
    @Final
    private List<NoiseChunk.BlockStateFiller> materialRuleList;

    /** @author PRTS @reason Eliminate per-block Iterators$ArrayItr allocation during NoiseChunk fill. */
    @Overwrite
    @Nullable
    public BlockState calculate(DensityFunction.FunctionContext context) {
        List<NoiseChunk.BlockStateFiller> list = this.materialRuleList;
        for (int i = 0, n = list.size(); i < n; i++) {
            BlockState state = list.get(i).calculate(context);
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
