/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import io.izzel.arclight.neoforge.prts.kernel.PrtsSmartBlockEntityAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Short-circuits steady-state server ticks for exact whitelisted passive Create relays
 * (SimpleKineticBlockEntity, GearboxBlockEntity, BracketedKineticBlockEntity) while preserving
 * initialization, lazyTick cadence, validationCountdown, flicker decay, and networkDirty sync. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.base.KineticBlockEntity", remap = false)
public abstract class PrtsCreatePassiveKineticFastMixin extends BlockEntity {

    @Shadow(remap = false)
    public boolean updateSpeed;
    @Shadow(remap = false)
    public boolean networkDirty;
    @Shadow(remap = false)
    public int preventSpeedUpdate;
    @Shadow(remap = false)
    private int flickerTally;
    @Shadow(remap = false)
    private int validationCountdown;

    @Unique
    private final boolean prts$isExactPassive = PrtsModConcurrency.isExactPassiveCreateKinetic(this.getClass());

    protected PrtsCreatePassiveKineticFastMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void prts$fastSteadyStatePassiveTick(CallbackInfo ci) {
        if (!this.prts$isExactPassive || !KernelSettings.modParallelFast()) {
            return;
        }
        if (this.level == null || this.level.isClientSide) {
            return;
        }
        if (this.updateSpeed || this.networkDirty || this.flickerTally > 0 || this.preventSpeedUpdate != 0) {
            return;
        }
        if (this.validationCountdown <= 0) {
            return;
        }
        if (this instanceof PrtsSmartBlockEntityAccess smart) {
            if (!smart.prts$isSmartInitialized()
                || !smart.prts$hasOnlyPassiveBehaviours()
                || !smart.prts$tryDecrementLazyTickCounter()) {
                return;
            }
            this.validationCountdown--;
            ci.cancel();
        }
    }
}
