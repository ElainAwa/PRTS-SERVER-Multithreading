/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Backs DeployerHandler.CAPTURED_BLOCK_DROPS with ConcurrentHashMap so parallel deployers in
 * separate chunks can break blocks simultaneously without HashMap corruption. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.deployer.DeployerHandler", remap = false)
public abstract class PrtsCreateDeployerDropsMixin {

    @Shadow(remap = false)
    @Final
    @Mutable
    private static Map<BlockPos, List<ItemEntity>> CAPTURED_BLOCK_DROPS;

    @Shadow(remap = false)
    @Final
    @Mutable
    public static Map<BlockPos, List<ItemEntity>> CAPTURED_BLOCK_DROPS_VIEW;

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void prts$useConcurrentCapturedDrops(CallbackInfo ci) {
        CAPTURED_BLOCK_DROPS = new ConcurrentHashMap<>();
        CAPTURED_BLOCK_DROPS_VIEW = Collections.unmodifiableMap(CAPTURED_BLOCK_DROPS);
    }
}
