/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.destroystokyo.paper.profile;

import java.util.Set;
import java.util.UUID;

/**
 * Paper profile view backed by the server profile.
 */
public interface PlayerProfile extends org.bukkit.profile.PlayerProfile {

    UUID getId();

    Set<ProfileProperty> getProperties();

    boolean hasProperty(String property);

    default boolean hasTextures() {
        return this.hasProperty("textures");
    }
}
