/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.monster.piglin.PiglinBridge;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import org.bukkit.craftbukkit.v.entity.CraftPiglin;

public final class PaperPiglins {

    private PaperPiglins() {
    }

    public static void setChargingCrossbow(CraftPiglin piglin, boolean chargingCrossbow) {
        piglin.getHandle().setChargingCrossbow(chargingCrossbow);
    }

    public static boolean isChargingCrossbow(CraftPiglin piglin) {
        return ((PiglinBridge) piglin.getHandle()).bridge$isChargingCrossbow();
    }

    public static void setDancing(CraftPiglin piglin, boolean dancing) {
        Piglin handle = piglin.getHandle();
        if (dancing) {
            handle.getBrain().setMemory(MemoryModuleType.DANCING, true);
            handle.getBrain().setMemory(MemoryModuleType.CELEBRATE_LOCATION, handle.getOnPos());
        } else {
            handle.getBrain().eraseMemory(MemoryModuleType.DANCING);
            handle.getBrain().eraseMemory(MemoryModuleType.CELEBRATE_LOCATION);
        }
    }

    public static void setDancing(CraftPiglin piglin, long duration) {
        Piglin handle = piglin.getHandle();
        handle.getBrain().setMemoryWithExpiry(MemoryModuleType.DANCING, true, duration);
        handle.getBrain().setMemoryWithExpiry(MemoryModuleType.CELEBRATE_LOCATION, handle.getOnPos(), duration);
    }

    public static boolean isDancing(CraftPiglin piglin) {
        return piglin.getHandle().isDancing();
    }
}
