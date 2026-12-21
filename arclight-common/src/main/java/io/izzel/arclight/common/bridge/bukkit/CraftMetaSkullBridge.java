/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.bridge.bukkit;

import net.minecraft.world.item.component.ResolvableProfile;

public interface CraftMetaSkullBridge {

    default ResolvableProfile bridge$getProfile() {
        throw new AssertionError();
    }

    default void bridge$setProfile(ResolvableProfile profile) {
        throw new AssertionError();
    }
}
