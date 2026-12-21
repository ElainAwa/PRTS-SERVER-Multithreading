/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import com.google.common.base.Preconditions;
import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.LightningBoltBridge;
import net.minecraft.server.level.ServerPlayer;
import org.bukkit.craftbukkit.v.entity.CraftLightningStrike;
import org.bukkit.entity.Entity;

public final class PaperLightningStrikes {

    private PaperLightningStrikes() {
    }

    public static Entity getCausingEntity(CraftLightningStrike strike) {
        ServerPlayer cause = strike.getHandle().getCause();
        return cause == null ? null : ((EntityBridge) cause).bridge$getBukkitEntity();
    }

    public static int getFlashCount(CraftLightningStrike strike) {
        return ((LightningBoltBridge) strike.getHandle()).bridge$getFlashes();
    }

    public static void setFlashCount(CraftLightningStrike strike, int flashes) {
        Preconditions.checkArgument(flashes >= 0, "Flashes has to be a positive number!");
        ((LightningBoltBridge) strike.getHandle()).bridge$setFlashes(flashes);
    }
}
