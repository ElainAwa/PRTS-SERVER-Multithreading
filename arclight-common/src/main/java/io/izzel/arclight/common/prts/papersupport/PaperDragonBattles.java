/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.level.dimension.end.EndDragonFightBridge;
import io.papermc.paper.math.Position;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.levelgen.feature.SpikeFeature;
import org.bukkit.entity.EnderCrystal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PaperDragonBattles {

    private PaperDragonBattles() {
    }

    public static int getGatewayCount(EndDragonFightBridge fight) {
        return fight.bridge$getGatewayCount() - fight.bridge$getRemainingGateways();
    }

    public static boolean spawnNewGateway(EndDragonFightBridge fight) {
        return fight.bridge$spawnNewGatewayIfPossible();
    }

    public static void spawnNewGateway(EndDragonFightBridge fight, Position position) {
        fight.bridge$spawnNewGateway(new BlockPos(position.blockX(), position.blockY(), position.blockZ()));
    }

    public static List<EnderCrystal> getRespawnCrystals(EndDragonFightBridge fight) {
        List<EndCrystal> crystals = fight.bridge$getRespawnCrystals();
        if (crystals == null) {
            return Collections.emptyList();
        }
        return wrap(crystals);
    }

    public static List<EnderCrystal> getHealingCrystals(EndDragonFightBridge fight) {
        ServerLevel level = fight.bridge$getLevel();
        List<EndCrystal> crystals = new ArrayList<>();
        for (SpikeFeature.EndSpike spike : SpikeFeature.getSpikesForLevel(level)) {
            crystals.addAll(level.getEntitiesOfClass(EndCrystal.class, spike.getTopBoundingBox()));
        }
        return wrap(crystals);
    }

    private static List<EnderCrystal> wrap(List<EndCrystal> crystals) {
        List<EnderCrystal> wrapped = new ArrayList<>();
        for (EndCrystal crystal : crystals) {
            if (!crystal.isRemoved() && crystal.isAlive()) {
                wrapped.add((EnderCrystal) ((EntityBridge) crystal).bridge$getBukkitEntity());
            }
        }
        return Collections.unmodifiableList(wrapped);
    }
}
