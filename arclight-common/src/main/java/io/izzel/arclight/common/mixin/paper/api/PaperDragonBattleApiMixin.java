/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.mixin.paper.api;

import org.spongepowered.asm.mixin.Mixin;

// Paper methods on org.bukkit.boss.DragonBattle.
// Calls with no server behavior are unsupported.
@Mixin(value = org.bukkit.boss.DragonBattle.class, remap = false)
public interface PaperDragonBattleApiMixin {

    public default int getGatewayCount() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean spawnNewGateway() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default void spawnNewGateway(io.papermc.paper.math.Position arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<org.bukkit.entity.EnderCrystal> getRespawnCrystals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default java.util.List<org.bukkit.entity.EnderCrystal> getHealingCrystals() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
