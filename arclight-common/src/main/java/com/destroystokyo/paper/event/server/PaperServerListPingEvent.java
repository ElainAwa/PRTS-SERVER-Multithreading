/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public class PaperServerListPingEvent extends org.bukkit.event.server.ServerListPingEvent implements org.bukkit.event.Cancellable {

    public PaperServerListPingEvent(com.destroystokyo.paper.network.StatusClient arg0, java.lang.String arg1, int arg2, int arg3, java.lang.String arg4, int arg5, org.bukkit.util.CachedServerIcon arg6) {
        super((java.lang.String) null, (java.net.InetAddress) null, (java.lang.String) null, 0);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public PaperServerListPingEvent(com.destroystokyo.paper.network.StatusClient arg0, net.kyori.adventure.text.Component arg1, int arg2, int arg3, java.lang.String arg4, int arg5, org.bukkit.util.CachedServerIcon arg6) {
        super((java.lang.String) null, (java.net.InetAddress) null, (java.lang.String) null, 0);
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.network.StatusClient getClient() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getNumPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setNumPlayers(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getMaxPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean shouldHidePlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setHidePlayers(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<com.destroystokyo.paper.event.server.PaperServerListPingEvent.ListedPlayerInfo> getListedPlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.List<com.destroystokyo.paper.profile.PlayerProfile> getPlayerSample() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.lang.String getVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setVersion(java.lang.String arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public int getProtocolVersion() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setProtocolVersion(int arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public org.bukkit.util.CachedServerIcon getServerIcon() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setServerIcon(org.bukkit.util.CachedServerIcon arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public boolean isCancelled() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setCancelled(boolean arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.util.Iterator<org.bukkit.entity.Player> iterator() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected java.lang.Object[] getOnlinePlayers() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    protected org.bukkit.entity.Player getBukkitPlayer(java.lang.Object arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private final class PlayerIterator implements java.util.Iterator<org.bukkit.entity.Player> {

        private PlayerIterator() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean hasNext() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public org.bukkit.entity.Player next() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void remove() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    public record ListedPlayerInfo(java.lang.String name, java.util.UUID id) {

        public final java.lang.String toString() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final int hashCode() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public final boolean equals(java.lang.Object arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String name() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.UUID id() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }

    private static final class UncheckedPlayerProfile implements com.destroystokyo.paper.profile.PlayerProfile {

        public UncheckedPlayerProfile(java.lang.String arg0, java.util.UUID arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.UUID getUniqueId() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getName() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String setName(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.UUID getId() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.UUID setId(java.util.UUID arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public org.bukkit.profile.PlayerTextures getTextures() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void setTextures(org.bukkit.profile.PlayerTextures arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.Set<com.destroystokyo.paper.profile.ProfileProperty> getProperties() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean hasProperty(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void setProperty(com.destroystokyo.paper.profile.ProfileProperty arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void setProperties(java.util.Collection<com.destroystokyo.paper.profile.ProfileProperty> arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean removeProperty(java.lang.String arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public void clearProperties() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean isComplete() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean completeFromCache() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean completeFromCache(boolean arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean completeFromCache(boolean arg0, boolean arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean complete(boolean arg0) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public boolean complete(boolean arg0, boolean arg1) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.concurrent.CompletableFuture<com.destroystokyo.paper.profile.PlayerProfile> update() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public org.bukkit.profile.PlayerProfile clone() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.Map<java.lang.String, java.lang.Object> serialize() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }
    }
}
