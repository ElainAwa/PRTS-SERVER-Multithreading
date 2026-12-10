/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.papermc.paper.event.world;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class StructuresLocateEvent extends org.bukkit.event.world.WorldEvent implements org.bukkit.event.Cancellable {

    public StructuresLocateEvent(org.bukkit.World arg0, org.bukkit.Location arg1, java.util.List<org.bukkit.generator.structure.Structure> arg2, int arg3, boolean arg4) {
        super((org.bukkit.World) null);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.Location getOrigin() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public io.papermc.paper.event.world.StructuresLocateEvent.Result getResult() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setResult(io.papermc.paper.event.world.StructuresLocateEvent.Result arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<org.bukkit.generator.structure.Structure> getStructures() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setStructures(java.util.List<org.bukkit.generator.structure.Structure> arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getRadius() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setRadius(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldFindUnexplored() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setFindUnexplored(boolean arg0) {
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

    public record Result(io.papermc.paper.math.Position pos, org.bukkit.generator.structure.Structure structure) {

        public org.bukkit.Location position() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final java.lang.String toString() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public io.papermc.paper.math.Position pos() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public org.bukkit.generator.structure.Structure structure() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
