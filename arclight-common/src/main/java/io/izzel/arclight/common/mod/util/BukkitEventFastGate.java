/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mod.util;

import org.bukkit.event.HandlerList;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityAirChangeEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityPoseChangeEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.inventory.HopperInventorySearchEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerMoveEvent;

import java.util.concurrent.atomic.AtomicLong;

/** Dynamically refreshed zero-listener boolean gates for high-frequency Bukkit events so
 * zero-listener paths avoid Craft wrapper allocations and host event roundtrips while
 * preserving exact Bukkit semantics whenever any plugin listener is registered. */
public final class BukkitEventFastGate {

    private static volatile boolean initialized;
    private static final AtomicLong REFRESH_EPOCH = new AtomicLong();

    private static volatile boolean entityPotionEffect = true;
    private static volatile boolean entityRemove = true;
    private static volatile boolean entityPoseChange = true;
    private static volatile boolean entityAirChange = true;
    private static volatile boolean entityCombust = true;
    private static volatile boolean entityRegainHealth = true;
    private static volatile boolean blockPhysics = true;
    private static volatile boolean blockGrow = true;
    private static volatile boolean inventoryMoveItem = true;
    private static volatile boolean inventoryPickupItem = true;
    private static volatile boolean hopperInventorySearch = true;
    private static volatile boolean playerMove = true;
    private static volatile boolean playerAnimation = true;
    private static volatile boolean creatureSpawn = true;

    private BukkitEventFastGate() {
    }

    /** Re-evaluates all tracked HandlerLists; invoked on plugin register, disable, and HandlerList bake. */
    public static void refreshAll() {
        entityPotionEffect = probe(EntityPotionEffectEvent::getHandlerList);
        entityRemove = probe(EntityRemoveEvent::getHandlerList);
        entityPoseChange = probe(EntityPoseChangeEvent::getHandlerList);
        entityAirChange = probe(EntityAirChangeEvent::getHandlerList);
        entityCombust = probe(EntityCombustEvent::getHandlerList);
        entityRegainHealth = probe(EntityRegainHealthEvent::getHandlerList);
        blockPhysics = probe(BlockPhysicsEvent::getHandlerList);
        blockGrow = probe(BlockGrowEvent::getHandlerList);
        inventoryMoveItem = probe(InventoryMoveItemEvent::getHandlerList);
        inventoryPickupItem = probe(InventoryPickupItemEvent::getHandlerList);
        hopperInventorySearch = probe(HopperInventorySearchEvent::getHandlerList);
        playerMove = probe(PlayerMoveEvent::getHandlerList);
        playerAnimation = probe(PlayerAnimationEvent::getHandlerList);
        creatureSpawn = probe(CreatureSpawnEvent::getHandlerList);
        initialized = true;
        REFRESH_EPOCH.incrementAndGet();
    }

    private static void ensureInit() {
        if (!initialized) {
            refreshAll();
        }
    }

    private static boolean probe(java.util.function.Supplier<HandlerList> supplier) {
        try {
            HandlerList list = supplier.get();
            return list != null && list.getRegisteredListeners().length > 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static long refreshEpoch() {
        return REFRESH_EPOCH.get();
    }

    public static boolean hasEntityPotionEffectListeners() {
        ensureInit();
        return entityPotionEffect;
    }

    public static boolean hasEntityRemoveListeners() {
        ensureInit();
        return entityRemove;
    }

    public static boolean hasEntityPoseChangeListeners() {
        ensureInit();
        return entityPoseChange;
    }

    public static boolean hasEntityAirChangeListeners() {
        ensureInit();
        return entityAirChange;
    }

    public static boolean hasEntityCombustListeners() {
        ensureInit();
        return entityCombust;
    }

    public static boolean hasEntityRegainHealthListeners() {
        ensureInit();
        return entityRegainHealth;
    }

    public static boolean hasBlockPhysicsListeners() {
        ensureInit();
        return blockPhysics;
    }

    public static boolean hasBlockGrowListeners() {
        ensureInit();
        return blockGrow;
    }

    public static boolean hasInventoryMoveItemListeners() {
        ensureInit();
        return inventoryMoveItem;
    }

    public static boolean hasInventoryPickupItemListeners() {
        ensureInit();
        return inventoryPickupItem;
    }

    public static boolean hasHopperInventorySearchListeners() {
        ensureInit();
        return hopperInventorySearch;
    }

    public static boolean hasPlayerMoveListeners() {
        ensureInit();
        return playerMove;
    }

    public static boolean hasPlayerAnimationListeners() {
        ensureInit();
        return playerAnimation;
    }

    public static boolean hasCreatureSpawnListeners() {
        ensureInit();
        return creatureSpawn;
    }
}
