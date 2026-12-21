/* SPDX-License-Identifier: GPL-3.0-or-later */
package io.izzel.arclight.common.prts.support;

import io.izzel.arclight.common.bridge.core.world.entity.AreaEffectCloudBridge;
import java.util.UUID;
import org.bukkit.craftbukkit.v.entity.CraftAreaEffectCloud;

public final class PaperAreaEffectClouds {

    private PaperAreaEffectClouds() {
    }

    public static UUID getOwnerUniqueId(CraftAreaEffectCloud cloud) {
        return ((AreaEffectCloudBridge) cloud.getHandle()).bridge$getOwnerUUID();
    }

    public static void setOwnerUniqueId(CraftAreaEffectCloud cloud, UUID ownerUuid) {
        cloud.getHandle().setOwner(null);
        ((AreaEffectCloudBridge) cloud.getHandle()).bridge$setOwnerUUID(ownerUuid);
    }
}
