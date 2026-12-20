package io.izzel.arclight.common.bridge.core.world.entity.animal;

public interface TurtleBridge extends AnimalBridge {

    int bridge$getDigging();

    void bridge$setDigging(boolean digging);

    void bridge$setDigging(int i);

    void bridge$setHasEgg(boolean b);

    default net.minecraft.core.BlockPos bridge$getHomePos() {
        return net.minecraft.core.BlockPos.ZERO;
    }

    default boolean bridge$isGoingHome() {
        return false;
    }
}
