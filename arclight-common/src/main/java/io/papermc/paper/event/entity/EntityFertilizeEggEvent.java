/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class EntityFertilizeEggEvent extends org.bukkit.event.entity.EntityEvent implements org.bukkit.event.Cancellable {

    public EntityFertilizeEggEvent(org.bukkit.entity.LivingEntity arg0, org.bukkit.entity.LivingEntity arg1, org.bukkit.entity.Player arg2, org.bukkit.inventory.ItemStack arg3, int arg4) {
        super((org.bukkit.entity.Entity) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getEntity() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getMother() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.LivingEntity getFather() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.entity.Player getBreeder() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.inventory.ItemStack getBredWith() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getExperience() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setExperience(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }
}
