/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.event.server;

/**
 * Signature of the 1.21.1 paper type. Calls with no server behavior are unsupported.
 */
public final class GS4QueryEvent extends org.bukkit.event.Event {

    public GS4QueryEvent(com.destroystokyo.paper.event.server.GS4QueryEvent.QueryType arg0, java.net.InetAddress arg1, com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse arg2) {
        super();
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryType getQueryType() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public java.net.InetAddress getQuerierAddress() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse getResponse() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    public void setResponse(com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse arg0) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    private static final org.bukkit.event.HandlerList HANDLERS = new org.bukkit.event.HandlerList();

    public org.bukkit.event.HandlerList getHandlers() {
        return HANDLERS;
    }

    public static org.bukkit.event.HandlerList getHandlerList() {
        return HANDLERS;
    }

    public enum QueryType {
        BASIC,
        FULL;

    }

    public static final class QueryResponse {

        private QueryResponse(java.lang.String arg0, java.lang.String arg1, java.lang.String arg2, int arg3, int arg4, java.lang.String arg5, int arg6, java.util.Collection<java.lang.String> arg7, java.lang.String arg8, java.util.Collection<com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.PluginInformation> arg9) {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getMotd() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getGameVersion() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getMap() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int getCurrentPlayers() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int getMaxPlayers() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getHostname() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public int getPort() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.Collection<java.lang.String> getPlayers() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.lang.String getServerVersion() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public java.util.Collection<com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.PluginInformation> getPlugins() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder toBuilder() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder builder() {
            throw new UnsupportedOperationException("UNSUPPORTED");
        }

        public static final class Builder {

            private Builder() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder motd(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder gameVersion(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder map(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder currentPlayers(int arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder maxPlayers(int arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder hostname(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder port(int arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder players(java.util.Collection<java.lang.String> arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder players(java.lang.String... arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder clearPlayers() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder serverVersion(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder plugins(java.util.Collection<com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.PluginInformation> arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder plugins(com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.PluginInformation... arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.Builder clearPlugins() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse build() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }
        }

        public static class PluginInformation {

            public PluginInformation(java.lang.String arg0, java.lang.String arg1) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public java.lang.String getName() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public void setName(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public void setVersion(java.lang.String arg0) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public java.lang.String getVersion() {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }

            public static com.destroystokyo.paper.event.server.GS4QueryEvent.QueryResponse.PluginInformation of(java.lang.String arg0, java.lang.String arg1) {
                throw new UnsupportedOperationException("UNSUPPORTED");
            }
        }
    }
}
