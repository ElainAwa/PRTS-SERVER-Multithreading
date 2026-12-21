/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.bukkit.CraftBlockStateBridge;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.block.entity.BeaconBlockEntityBridge;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.bukkit.craftbukkit.v.CraftWorld;
import org.bukkit.craftbukkit.v.block.CraftBeacon;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public final class PaperBeacons {

    private PaperBeacons() {
    }

    public static Component customName(BeaconBlockEntity snapshot) {
        return snapshot.getCustomName() == null ? null : PaperAdventure.toAdventure(snapshot.getCustomName());
    }

    public static void customName(BeaconBlockEntity snapshot, Component customName) {
        snapshot.setCustomName(customName == null ? null : PaperAdventure.toVanilla(customName));
    }

    public static double getEffectRange(BeaconBlockEntity snapshot) {
        return ((BeaconBlockEntityBridge) snapshot).bridge$getEffectRange();
    }

    public static void setEffectRange(BeaconBlockEntity snapshot, double range) {
        ((BeaconBlockEntityBridge) snapshot).bridge$setEffectRange(range);
    }

    public static void resetEffectRange(BeaconBlockEntity snapshot) {
        ((BeaconBlockEntityBridge) snapshot).bridge$resetEffectRange();
    }

    public static Collection<LivingEntity> getEntitiesInRange(CraftBeacon beacon) {
        ((CraftBlockStateBridge) (Object) beacon).bridge$ensureNoWorldGeneration();
        Level level = ((CraftWorld) beacon.getWorld()).getHandle();
        BlockPos pos = new BlockPos(beacon.getX(), beacon.getY(), beacon.getZ());
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof BeaconBlockEntity tile)) {
            return new ArrayList<>();
        }
        double range = ((BeaconBlockEntityBridge) tile).bridge$getEffectRange();
        AABB box = new AABB(pos).inflate(range).expandTowards(0.0D, level.getHeight(), 0.0D);
        List<net.minecraft.world.entity.player.Player> players =
            level.getEntitiesOfClass(net.minecraft.world.entity.player.Player.class, box);
        List<LivingEntity> bukkit = new ArrayList<>(players.size());
        for (net.minecraft.world.entity.player.Player player : players) {
            bukkit.add((Player) ((EntityBridge) player).bridge$getBukkitEntity());
        }
        return bukkit;
    }
}
