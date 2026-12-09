package io.izzel.arclight.common.bridge.optimization;

import net.minecraft.world.phys.AABB;

public interface EntityBridge_ActivationRange {

    void bridge$inactiveTick();

    void bridge$updateActivation();

    void bridge$markActivated(int currentTick);

    void bridge$updateActivationWithBoxes(int currentTick, AABB miscBB, AABB raiderBB,
                                          AABB animalBB, AABB monsterBB);
}
