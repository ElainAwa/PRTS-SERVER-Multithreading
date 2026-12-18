/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.paper.profile;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class PaperGameProfile implements PlayerProfile {

    private final CraftPlayerProfile bukkit;

    public PaperGameProfile(GameProfile profile) {
        this(new CraftPlayerProfile(profile));
    }

    public PaperGameProfile(CraftPlayerProfile profile) {
        this.bukkit = profile;
    }

    @Override
    public String getName() {
        return this.bukkit.getName();
    }

    @Override
    public String setName(String name) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public UUID getId() {
        return this.bukkit.getUniqueId();
    }

    @Override
    public UUID getUniqueId() {
        return this.getId();
    }

    @Override
    public UUID setId(UUID uuid) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public Set<ProfileProperty> getProperties() {
        GameProfile profile = this.completeProfile();
        if (profile == null) {
            return Set.of();
        }
        Set<ProfileProperty> properties = new HashSet<>();
        for (Property property : profile.getProperties().values()) {
            properties.add(new ProfileProperty(property.name(), property.value(), property.signature()));
        }
        return Set.copyOf(properties);
    }

    @Override
    public boolean hasProperty(String property) {
        GameProfile profile = this.completeProfile();
        return profile != null && profile.getProperties().containsKey(property);
    }

    @Override
    public void setProperty(ProfileProperty property) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void setProperties(Collection<ProfileProperty> properties) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public boolean removeProperty(String property) {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public void clearProperties() {
        throw new UnsupportedOperationException("UNSUPPORTED");
    }

    @Override
    public PlayerTextures getTextures() {
        return this.bukkit.getTextures();
    }

    @Override
    public void setTextures(PlayerTextures textures) {
        this.bukkit.setTextures(textures);
    }

    @Override
    public boolean isComplete() {
        return this.bukkit.isComplete();
    }

    @Override
    public boolean completeFromCache() {
        return this.isComplete();
    }

    @Override
    public boolean completeFromCache(boolean onlineMode) {
        return this.isComplete();
    }

    @Override
    public boolean completeFromCache(boolean lookupUUID, boolean onlineMode) {
        return this.isComplete();
    }

    @Override
    public boolean complete(boolean textures) {
        return this.isComplete();
    }

    @Override
    public boolean complete(boolean textures, boolean onlineMode) {
        return this.isComplete();
    }

    @Override
    public Map<String, Object> serialize() {
        return this.bukkit.serialize();
    }

    @Override
    public PlayerProfile clone() {
        return new PaperGameProfile(this.bukkit.clone());
    }

    @Override
    public CompletableFuture<PlayerProfile> update() {
        return this.bukkit.update().thenApply(updated -> {
            if (updated instanceof CraftPlayerProfile craft) {
                return new PaperGameProfile(craft);
            }
            return this;
        });
    }

    // buildGameProfile constructs GameProfile, which rejects a missing id or name.
    private GameProfile completeProfile() {
        if (this.bukkit.getUniqueId() == null || this.bukkit.getName() == null) {
            return null;
        }
        return this.bukkit.buildGameProfile();
    }
}
