/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.kernel.config.KernelSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Suppresses redundant 5-tick BoilerData notifyUpdate broadcasts when discrete boiler state is unchanged,
 * while preserving exact water-rate updates at zero water-level for goggle diagnostics and an 80-tick heartbeat. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.fluids.tank.BoilerData", remap = false)
public abstract class PrtsCreateBoilerDataFastMixin {

    @Shadow(remap = false)
    public boolean passiveHeat;

    @Shadow(remap = false)
    public int activeHeat;

    @Shadow(remap = false)
    public float waterSupply;

    @Shadow(remap = false)
    public int attachedEngines;

    @Shadow(remap = false)
    public int attachedWhistles;

    @Shadow(remap = false)
    public abstract int getMaxHeatLevelForWaterSupply();

    @Unique
    private boolean prts$hasSynced;
    @Unique
    private int prts$lastWaterLevel;
    @Unique
    private int prts$lastActiveHeat;
    @Unique
    private boolean prts$lastPassiveHeat;
    @Unique
    private int prts$lastEngines;
    @Unique
    private int prts$lastWhistles;
    @Unique
    private float prts$lastWaterSupply;
    @Unique
    private int prts$skippedSamples;

    @WrapOperation(
        method = "tick(Lcom/simibubi/create/content/fluids/tank/FluidTankBlockEntity;)V",
        at = @At(
            value = "INVOKE",
            target = "Lcom/simibubi/create/content/fluids/tank/FluidTankBlockEntity;notifyUpdate()V",
            ordinal = 1),
        remap = false)
    private void prts$dedupSteadyBoilerNotifyUpdate(@Coerce Object controller, Operation<Void> original) {
        if (!KernelSettings.modParallelFast()) {
            original.call(controller);
            return;
        }
        int waterLevel = this.getMaxHeatLevelForWaterSupply();
        boolean discreteSame = this.prts$hasSynced
            && this.prts$lastWaterLevel == waterLevel
            && this.prts$lastActiveHeat == this.activeHeat
            && this.prts$lastPassiveHeat == this.passiveHeat
            && this.prts$lastEngines == this.attachedEngines
            && this.prts$lastWhistles == this.attachedWhistles;
        boolean waterFloatSame = Float.compare(this.prts$lastWaterSupply, this.waterSupply) == 0;
        if (discreteSame && (waterLevel > 0 || waterFloatSame)) {
            if (waterFloatSame || ++this.prts$skippedSamples < 16) {
                return;
            }
        }
        this.prts$hasSynced = true;
        this.prts$lastWaterLevel = waterLevel;
        this.prts$lastActiveHeat = this.activeHeat;
        this.prts$lastPassiveHeat = this.passiveHeat;
        this.prts$lastEngines = this.attachedEngines;
        this.prts$lastWhistles = this.attachedWhistles;
        this.prts$lastWaterSupply = this.waterSupply;
        this.prts$skippedSamples = 0;
        original.call(controller);
    }
}
