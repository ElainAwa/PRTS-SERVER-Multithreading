package io.izzel.arclight.common.mixin.core.network;

import com.mojang.authlib.properties.Property;
import io.izzel.arclight.common.bridge.core.network.ConnectionBridge;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(Connection.class)
public class ConnectionMixin implements ConnectionBridge {

    @Shadow public boolean disconnectionHandled;
    public java.util.UUID spoofedUUID;
    public com.mojang.authlib.properties.Property[] spoofedProfile;
    public String hostname;
    public String paper$clientBrand;
    public int paper$protocolVersion = -1;
    public java.net.InetSocketAddress paper$virtualHost;

    @Override
    public UUID bridge$getSpoofedUUID() {
        return spoofedUUID;
    }

    @Override
    public void bridge$setSpoofedUUID(UUID spoofedUUID) {
        this.spoofedUUID = spoofedUUID;
    }

    @Override
    public Property[] bridge$getSpoofedProfile() {
        return spoofedProfile;
    }

    @Override
    public void bridge$setSpoofedProfile(Property[] spoofedProfile) {
        this.spoofedProfile = spoofedProfile;
    }

    @Override
    public String bridge$getHostname() {
        return hostname;
    }

    @Override
    public void bridge$setHostname(String hostname) {
        this.hostname = hostname;
    }

    @Override
    public String bridge$getClientBrand() {
        return this.paper$clientBrand;
    }

    @Override
    public void bridge$setClientBrand(String brand) {
        this.paper$clientBrand = brand;
    }

    @Override
    public int bridge$getProtocolVersion() {
        return this.paper$protocolVersion;
    }

    @Override
    public void bridge$setProtocolVersion(int protocolVersion) {
        this.paper$protocolVersion = protocolVersion;
    }

    @Override
    public java.net.InetSocketAddress bridge$getVirtualHost() {
        return this.paper$virtualHost;
    }

    @Override
    public void bridge$setVirtualHost(java.net.InetSocketAddress virtualHost) {
        this.paper$virtualHost = virtualHost;
    }

    @Inject(method = "handleDisconnection", at = @At("HEAD"), cancellable = true)
    private void arclight$noDisconnectTwiceWarn(CallbackInfo ci) {
        if (disconnectionHandled) {
            ci.cancel();
        }
    }
}
