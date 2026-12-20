/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.player.PlayerBridge;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.craftbukkit.v.block.CraftSign;
import org.bukkit.craftbukkit.v.entity.CraftHumanEntity;
import org.bukkit.craftbukkit.v.entity.CraftPlayer;
import org.bukkit.entity.FishHook;
import org.bukkit.event.inventory.InventoryCloseEvent;

public final class PaperHumanEntities {

    private PaperHumanEntities() {
    }

    public static void closeInventory(CraftHumanEntity human, InventoryCloseEvent.Reason reason) {
        ((PlayerBridge) human.getHandle()).bridge$pushInventoryCloseReason(reason);
        human.closeInventory();
    }

    public static FishHook getFishHook(CraftHumanEntity human) {
        Player handle = human.getHandle();
        if (handle.fishing == null) {
            return null;
        }
        return (FishHook) ((EntityBridge) handle.fishing).bridge$getBukkitEntity();
    }

    public static boolean isDeeplySleeping(CraftHumanEntity human) {
        return human.getHandle().isSleepingLongEnough();
    }

    public static void openSign(CraftHumanEntity human, Sign sign, Side side) {
        CraftSign.openSign(sign, (CraftPlayer) human, side);
    }

    public static org.bukkit.entity.Entity releaseLeftShoulderEntity(CraftHumanEntity human) {
        return releaseShoulder(human, true);
    }

    public static org.bukkit.entity.Entity releaseRightShoulderEntity(CraftHumanEntity human) {
        return releaseShoulder(human, false);
    }

    public static void setHurtDirection(CraftHumanEntity human, float hurtDirection) {
        ((PlayerBridge) human.getHandle()).bridge$setHurtDir(hurtDirection);
    }

    private static org.bukkit.entity.Entity releaseShoulder(CraftHumanEntity human, boolean left) {
        Entity entity = ((PlayerBridge) human.getHandle()).bridge$releaseShoulderEntity(left);
        return entity == null ? null : ((EntityBridge) entity).bridge$getBukkitEntity();
    }
}
