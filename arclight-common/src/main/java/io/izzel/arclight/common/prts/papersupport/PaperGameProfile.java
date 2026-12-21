/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.papersupport;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import com.google.common.base.Preconditions;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.world.item.component.ResolvableProfile;
import org.bukkit.craftbukkit.v.profile.CraftPlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class PaperGameProfile implements PlayerProfile {

    private CraftPlayerProfile bukkit;

    public PaperGameProfile(GameProfile profile) {
        this(new CraftPlayerProfile(profile));
    }

    public PaperGameProfile(CraftPlayerProfile profile) {
        this.bukkit = profile;
    }

    public PaperGameProfile(java.util.UUID uniqueId, String name) {
        this(new CraftPlayerProfile(uniqueId, name));
    }

    @Override
    public String getName() {
        return this.bukkit.getName();
    }

    @Override
    public String setName(String name) {
        String previous = this.getName();
        this.replace(this.bukkit.getUniqueId(), name, this.propertyMap());
        return previous;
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
        UUID previous = this.getId();
        this.replace(uuid, this.bukkit.getName(), this.propertyMap());
        return previous;
    }

    @Override
    public Set<ProfileProperty> getProperties() {
        Set<ProfileProperty> properties = new HashSet<>();
        for (Property property : this.propertyMap().values()) {
            properties.add(new ProfileProperty(property.name(), property.value(), property.signature()));
        }
        return Set.copyOf(properties);
    }

    @Override
    public boolean hasProperty(String property) {
        return this.propertyMap().containsKey(property);
    }

    @Override
    public void setProperty(ProfileProperty property) {
        Preconditions.checkArgument(property != null, "Profile property cannot be null");
        PropertyMap properties = this.propertyMap();
        properties.removeAll(property.getName());
        Preconditions.checkArgument(properties.size() < 16, "Cannot add more than 16 properties to a profile");
        properties.put(
            property.getName(),
            new Property(property.getName(), property.getValue(), property.getSignature())
        );
        this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
    }

    @Override
    public void setProperties(Collection<ProfileProperty> properties) {
        for (ProfileProperty property : properties) {
            this.setProperty(property);
        }
    }

    @Override
    public boolean removeProperty(String property) {
        PropertyMap properties = this.propertyMap();
        boolean removed = !properties.removeAll(property).isEmpty();
        if (removed) {
            this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
        }
        return removed;
    }

    @Override
    public void clearProperties() {
        PropertyMap properties = this.propertyMap();
        properties.clear();
        this.replace(this.bukkit.getUniqueId(), this.bukkit.getName(), properties);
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

    private PropertyMap propertyMap() {
        PropertyMap properties = new PropertyMap();
        properties.putAll(this.bukkit.buildResolvableProfile().properties());
        return properties;
    }

    private void replace(UUID uniqueId, String name, PropertyMap properties) {
        this.bukkit = new CraftPlayerProfile(
            new ResolvableProfile(Optional.ofNullable(name), Optional.ofNullable(uniqueId), properties)
        );
    }
}
