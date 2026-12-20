/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.core.world.level.dimension.end;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;

import java.util.List;

public interface EndDragonFightBridge {

    default int bridge$getGatewayCount() {
        return 20;
    }

    default int bridge$getRemainingGateways() {
        return 0;
    }

    default boolean bridge$spawnNewGatewayIfPossible() {
        return false;
    }

    default void bridge$spawnNewGateway(BlockPos pos) {
    }

    default List<EndCrystal> bridge$getRespawnCrystals() {
        return List.of();
    }

    default ServerLevel bridge$getLevel() {
        throw new AssertionError();
    }
}
