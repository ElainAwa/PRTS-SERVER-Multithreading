package io.izzel.arclight.common.bridge.core.world.entity.animal;

import java.util.UUID;

public interface FoxBridge extends AnimalBridge {

    void bridge$addTrustedUUID(UUID uuidIn);

    default boolean bridge$isDefending() {
        return false;
    }

    default void bridge$setDefending(boolean defending) {
    }

    default void bridge$setFaceplanted(boolean faceplanted) {
    }
}
