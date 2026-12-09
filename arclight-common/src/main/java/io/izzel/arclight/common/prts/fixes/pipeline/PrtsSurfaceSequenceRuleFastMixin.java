/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;

/** Replaces per-block ImmutableList iterator allocation in {@code SurfaceRules.SequenceRule#tryApply}
 * with an indexed loop over the underlying rule list. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$SequenceRule")
public abstract class PrtsSurfaceSequenceRuleFastMixin {

    @Shadow
    @Final
    private List<?> rules;

    /** @author PRTS @reason Eliminate per-block Iterators$ArrayItr allocation during surface building. */
    @Overwrite
    @Nullable
    public BlockState tryApply(int x, int y, int z) {
        List<?> list = this.rules;
        for (int i = 0, n = list.size(); i < n; i++) {
            BlockState state = ((PrtsSurfaceRuleAccessor) list.get(i)).prts$tryApply(x, y, z);
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
