/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.core.world.entity.monster.warden;

import io.izzel.arclight.common.bridge.core.world.entity.monster.warden.WardenSpawnTrackerBridge;
import net.minecraft.world.entity.monster.warden.WardenSpawnTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(WardenSpawnTracker.class)
public abstract class WardenSpawnTrackerMixin implements WardenSpawnTrackerBridge {

    @Shadow
    private int ticksSinceLastWarning;

    @Shadow
    private int cooldownTicks;

    @Override
    public int bridge$getTicksSinceLastWarning() {
        return this.ticksSinceLastWarning;
    }

    @Override
    public void bridge$setTicksSinceLastWarning(int ticks) {
        this.ticksSinceLastWarning = ticks;
    }

    @Override
    public int bridge$getCooldownTicks() {
        return this.cooldownTicks;
    }

    @Override
    public void bridge$setCooldownTicks(int ticks) {
        this.cooldownTicks = ticks;
    }

    @Invoker("increaseWarningLevel")
    abstract void arclight$increaseWarningLevel();

    @Override
    public void bridge$increaseWarningLevel() {
        this.arclight$increaseWarningLevel();
    }
}
