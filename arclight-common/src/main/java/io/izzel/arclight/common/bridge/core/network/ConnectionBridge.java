package io.izzel.arclight.common.bridge.core.network;

import com.mojang.authlib.properties.Property;

import java.net.SocketAddress;
import java.util.UUID;

public interface ConnectionBridge {

    UUID bridge$getSpoofedUUID();

    void bridge$setSpoofedUUID(UUID spoofedUUID);

    Property[] bridge$getSpoofedProfile();

    void bridge$setSpoofedProfile(Property[] spoofedProfile);

    String bridge$getHostname();

    void bridge$setHostname(String hostname);

    default String bridge$getClientBrand() {
        return null;
    }

    default void bridge$setClientBrand(String brand) {
    }

    default int bridge$getProtocolVersion() {
        return -1;
    }

    default void bridge$setProtocolVersion(int protocolVersion) {
    }

    default java.net.InetSocketAddress bridge$getVirtualHost() {
        return null;
    }

    default void bridge$setVirtualHost(java.net.InetSocketAddress virtualHost) {
    }
}
