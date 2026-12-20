package io.izzel.arclight.common.bridge.core.world.entity.projectile;

import io.izzel.tools.product.Product;
import io.izzel.tools.product.Product2;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public interface FishingHookBridge {

    default Product2<Boolean, Integer> bridge$forge$onItemFished(List<ItemStack> stacks, int rodDamage, FishingHook hook) {
        return Product.of(false, rodDamage);
    }

    default int bridge$getTimeUntilLured() {
        return 0;
    }

    default void bridge$setTimeUntilLured(int ticks) {
    }

    default int bridge$getTimeUntilHooked() {
        return 0;
    }

    default void bridge$setTimeUntilHooked(int ticks) {
    }

    default float bridge$getFishAngle() {
        return 0.0F;
    }

    default void bridge$setFishAngle(float angle) {
    }

    default float bridge$getMinLureAngle() {
        return 0.0F;
    }

    default float bridge$getMaxLureAngle() {
        return 360.0F;
    }

    default void bridge$resetTimeUntilLured() {
    }
}
