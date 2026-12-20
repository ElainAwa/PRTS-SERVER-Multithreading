/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.item.ItemEntityBridge;
import net.minecraft.world.entity.item.ItemEntity;
import org.bukkit.craftbukkit.v.entity.CraftItem;
import org.bukkit.event.entity.EntityRemoveEvent;

public final class PaperItemEntities {

    private static final int NO_PICKUP_TIME = Short.MAX_VALUE;

    private PaperItemEntities() {
    }

    public static boolean canMobPickup(CraftItem item) {
        return bridge(item).bridge$canMobPickup();
    }

    public static void setCanMobPickup(CraftItem item, boolean canMobPickup) {
        bridge(item).bridge$setCanMobPickup(canMobPickup);
    }

    public static boolean canPlayerPickup(CraftItem item) {
        return item.getPickupDelay() != NO_PICKUP_TIME;
    }

    public static void setCanPlayerPickup(CraftItem item, boolean canPlayerPickup) {
        item.setPickupDelay(canPlayerPickup ? 0 : NO_PICKUP_TIME);
    }

    public static boolean willAge(CraftItem item) {
        return !item.isUnlimitedLifetime();
    }

    public static void setWillAge(CraftItem item, boolean willAge) {
        item.setUnlimitedLifetime(!willAge);
    }

    public static int getHealth(CraftItem item) {
        return bridge(item).bridge$getHealth();
    }

    public static void setHealth(CraftItem item, int health) {
        ItemEntity handle = item.getHandle();
        if (health <= 0) {
            handle.getItem().onDestroyed(handle);
            ((EntityBridge) handle).bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.PLUGIN);
            handle.discard();
        } else {
            bridge(item).bridge$setHealth(health);
        }
    }

    private static ItemEntityBridge bridge(CraftItem item) {
        return (ItemEntityBridge) item.getHandle();
    }
}
