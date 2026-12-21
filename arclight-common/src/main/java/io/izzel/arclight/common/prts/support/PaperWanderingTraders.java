/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.npc.WanderingTraderBridge;
import net.minecraft.core.BlockPos;
import org.bukkit.Location;
import org.bukkit.craftbukkit.v.entity.CraftWanderingTrader;
import org.bukkit.craftbukkit.v.util.CraftLocation;

public final class PaperWanderingTraders {

    private PaperWanderingTraders() {
    }

    public static boolean canDrinkPotion(CraftWanderingTrader trader) {
        return ((WanderingTraderBridge) trader.getHandle()).bridge$canDrinkPotion();
    }

    public static void setCanDrinkPotion(CraftWanderingTrader trader, boolean canDrinkPotion) {
        ((WanderingTraderBridge) trader.getHandle()).bridge$setCanDrinkPotion(canDrinkPotion);
    }

    public static boolean canDrinkMilk(CraftWanderingTrader trader) {
        return ((WanderingTraderBridge) trader.getHandle()).bridge$canDrinkMilk();
    }

    public static void setCanDrinkMilk(CraftWanderingTrader trader, boolean canDrinkMilk) {
        ((WanderingTraderBridge) trader.getHandle()).bridge$setCanDrinkMilk(canDrinkMilk);
    }

    public static Location getWanderingTowards(CraftWanderingTrader trader) {
        BlockPos pos = ((WanderingTraderBridge) trader.getHandle()).bridge$getWanderTarget();
        return pos == null ? null : CraftLocation.toBukkit(pos, trader.getWorld());
    }

    public static void setWanderingTowards(CraftWanderingTrader trader, Location location) {
        trader.getHandle().setWanderTarget(location == null ? null : CraftLocation.toBlockPosition(location));
    }
}
