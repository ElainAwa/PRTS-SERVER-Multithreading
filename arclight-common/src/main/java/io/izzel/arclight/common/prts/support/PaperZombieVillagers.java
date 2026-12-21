/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.LivingEntityBridge;
import io.izzel.arclight.common.bridge.core.world.entity.monster.ZombieVillagerBridge;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.monster.ZombieVillager;
import org.bukkit.craftbukkit.v.entity.CraftVillagerZombie;
import org.bukkit.event.entity.EntityPotionEffectEvent;

public final class PaperZombieVillagers {

    private PaperZombieVillagers() {
    }

    public static void setConversionTime(CraftVillagerZombie zombie, int time, boolean broadcastEntityEvent) {
        ZombieVillager handle = zombie.getHandle();
        if (time < 0) {
            handle.villagerConversionTime = -1;
            handle.getEntityData().set(ZombieVillager.DATA_CONVERTING_ID, false);
            handle.conversionStarter = null;
            ((LivingEntityBridge) handle).bridge$pushEffectCause(EntityPotionEffectEvent.Cause.CONVERSION);
            handle.removeEffect(MobEffects.DAMAGE_BOOST);
            return;
        }
        ((ZombieVillagerBridge) handle).bridge$startConverting(null, time, broadcastEntityEvent);
    }
}
