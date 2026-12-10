/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.entity;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public interface Pathfinder {

    public org.bukkit.entity.Mob getEntity();

    public void stopPathfinding();

    public boolean hasPath();

    public com.destroystokyo.paper.entity.Pathfinder.PathResult getCurrentPath();

    public com.destroystokyo.paper.entity.Pathfinder.PathResult findPath(org.bukkit.Location arg0);

    public com.destroystokyo.paper.entity.Pathfinder.PathResult findPath(org.bukkit.entity.LivingEntity arg0);

    public default boolean moveTo(org.bukkit.Location arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean moveTo(org.bukkit.Location arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean moveTo(org.bukkit.entity.LivingEntity arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean moveTo(org.bukkit.entity.LivingEntity arg0, double arg1) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public default boolean moveTo(com.destroystokyo.paper.entity.Pathfinder.PathResult arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean moveTo(com.destroystokyo.paper.entity.Pathfinder.PathResult arg0, double arg1);

    public boolean canOpenDoors();

    public void setCanOpenDoors(boolean arg0);

    public boolean canPassDoors();

    public void setCanPassDoors(boolean arg0);

    public boolean canFloat();

    public void setCanFloat(boolean arg0);

    public interface PathResult {

        public java.util.List<org.bukkit.Location> getPoints();

        public int getNextPointIndex();

        public org.bukkit.Location getNextPoint();

        public org.bukkit.Location getFinalPoint();

        public boolean canReachFinalPoint();
    }
}
