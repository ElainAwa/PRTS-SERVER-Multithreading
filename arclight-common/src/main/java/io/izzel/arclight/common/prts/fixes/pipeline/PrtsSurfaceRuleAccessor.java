/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.fixes.pipeline;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.common.mod.mixins.annotation.OnlyInPlatform;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import javax.annotation.Nullable;

/** Invoker for protected {@code SurfaceRules.SurfaceRule#tryApply}. */
@OnlyInPlatform(ArclightPlatform.NEOFORGE)
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$SurfaceRule")
public interface PrtsSurfaceRuleAccessor {

    @Invoker("tryApply")
    @Nullable
    BlockState prts$tryApply(int x, int y, int z);
}
