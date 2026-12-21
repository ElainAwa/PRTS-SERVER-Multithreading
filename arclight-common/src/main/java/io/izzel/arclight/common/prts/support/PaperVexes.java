/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.entity.EntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.VexBridge;
import net.minecraft.world.entity.Mob;
import org.bukkit.craftbukkit.v.entity.CraftMob;
import org.bukkit.craftbukkit.v.entity.CraftVex;

public final class PaperVexes {

    private PaperVexes() {
    }

    public static org.bukkit.entity.Mob getSummoner(CraftVex vex) {
        Mob owner = vex.getHandle().getOwner();
        return owner == null ? null : (org.bukkit.entity.Mob) ((EntityBridge) owner).bridge$getBukkitEntity();
    }

    public static void setSummoner(CraftVex vex, org.bukkit.entity.Mob summoner) {
        vex.getHandle().setOwner(summoner == null ? null : ((CraftMob) summoner).getHandle());
    }

    public static boolean hasLimitedLifetime(CraftVex vex) {
        return ((VexBridge) vex.getHandle()).bridge$hasLimitedLife();
    }

    public static void setLimitedLifetime(CraftVex vex, boolean hasLimitedLifetime) {
        ((VexBridge) vex.getHandle()).bridge$setHasLimitedLife(hasLimitedLifetime);
    }

    public static int getLimitedLifetimeTicks(CraftVex vex) {
        return ((VexBridge) vex.getHandle()).bridge$getLimitedLifeTicks();
    }

    public static void setLimitedLifetimeTicks(CraftVex vex, int ticks) {
        ((VexBridge) vex.getHandle()).bridge$setLimitedLifeTicks(ticks);
    }
}
