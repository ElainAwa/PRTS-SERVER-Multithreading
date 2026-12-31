/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.neoforge.mixin.prts.modsupport.create.kinetics;

import io.izzel.arclight.common.mod.mixins.annotation.LoadIfMod;
import io.izzel.arclight.common.prts.support.PrtsModConcurrency;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tracks whether a Create PressingBehaviour belt cycle already consumed its impact tick so a
 * single-tick order flip across chunk or wave boundaries cannot skip runningTicks == 120. */
@LoadIfMod(modid = "create", condition = LoadIfMod.ModCondition.PRESENT)
@Pseudo
@Mixin(targets = "com.simibubi.create.content.kinetics.press.PressingBehaviour", remap = false)
public abstract class PrtsCreatePressingBehaviourCycleMixin implements PrtsModConcurrency.PressBeltCycleBridge {

    @Shadow(remap = false)
    public int prevRunningTicks;

    @Shadow(remap = false)
    public int runningTicks;

    @Shadow(remap = false)
    public boolean running;

    @Shadow(remap = false)
    public abstract boolean inWorld();

    @Shadow(remap = false)
    public abstract boolean onBasin();

    @Unique
    private boolean prts$beltProcessedInCycle;

    @Inject(
        method = "start(Lcom/simibubi/create/content/kinetics/press/PressingBehaviour$Mode;)V",
        at = @At("HEAD"),
        remap = false)
    private void prts$resetBeltCycleOnStart(@Coerce Object mode, CallbackInfo ci) {
        this.prts$beltProcessedInCycle = false;
    }

    @Inject(
        method = "read(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/core/HolderLookup$Provider;Z)V",
        at = @At("RETURN"),
        remap = false)
    private void prts$syncBeltCycleOnRead(CompoundTag compound, HolderLookup.Provider registries,
                                          boolean clientPacket, CallbackInfo ci) {
        this.prts$beltProcessedInCycle = this.runningTicks > 120;
    }

    @Override
    public void prts$markBeltProcessedInCycle() {
        this.prts$beltProcessedInCycle = true;
    }

    @Override
    public boolean prts$isMissedBeltImpactTick() {
        return this.running
            && !this.prts$beltProcessedInCycle
            && this.prevRunningTicks == 120
            && this.runningTicks > 120
            && !this.inWorld()
            && !this.onBasin();
    }
}
