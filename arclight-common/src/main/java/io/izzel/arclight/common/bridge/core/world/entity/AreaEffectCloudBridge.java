package io.izzel.arclight.common.bridge.core.world.entity;

import java.util.UUID;

public interface AreaEffectCloudBridge {

    default UUID bridge$getOwnerUUID() {
        throw new AssertionError();
    }

    default void bridge$setOwnerUUID(UUID ownerUuid) {
        throw new AssertionError();
    }
}
