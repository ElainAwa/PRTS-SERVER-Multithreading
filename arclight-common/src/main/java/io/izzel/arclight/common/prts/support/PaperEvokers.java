/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.EvokerBridge;
import net.minecraft.world.entity.animal.Sheep;
import org.bukkit.craftbukkit.v.entity.CraftEvoker;
import org.bukkit.craftbukkit.v.entity.CraftSheep;

public final class PaperEvokers {

    private PaperEvokers() {
    }

    public static org.bukkit.entity.Sheep getWololoTarget(CraftEvoker evoker) {
        Sheep sheep = ((EvokerBridge) evoker.getHandle()).bridge$getWololoTarget();
        return sheep == null ? null : (org.bukkit.entity.Sheep) ((EntityBridge) sheep).bridge$getBukkitEntity();
    }

    public static void setWololoTarget(CraftEvoker evoker, org.bukkit.entity.Sheep sheep) {
        ((EvokerBridge) evoker.getHandle()).bridge$setWololoTarget(
            sheep == null ? null : ((CraftSheep) sheep).getHandle()
        );
    }
}
