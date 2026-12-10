/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class WaterBottleSplashEvent extends org.bukkit.event.entity.PotionSplashEvent {

    public WaterBottleSplashEvent(org.bukkit.entity.ThrownPotion arg0, org.bukkit.entity.Entity arg1, org.bukkit.block.Block arg2, org.bukkit.block.BlockFace arg3, java.util.Map<org.bukkit.entity.LivingEntity, java.lang.Double> arg4, java.util.Set<org.bukkit.entity.LivingEntity> arg5, java.util.Set<org.bukkit.entity.LivingEntity> arg6) {
        super((org.bukkit.entity.ThrownPotion) null, (java.util.Map) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getToDamage() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void doNotDamageAsWaterSensitive(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void damageAsWaterSensitive(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getToRehydrate() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getToExtinguish() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Collection<org.bukkit.entity.LivingEntity> getAffectedEntities() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public double getIntensity(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setIntensity(org.bukkit.entity.LivingEntity arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }
}
