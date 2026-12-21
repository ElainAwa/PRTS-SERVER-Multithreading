package io.izzel.arclight.common.mixin.core.world.entity.animal;

import io.izzel.arclight.common.bridge.core.world.entity.animal.RabbitBridge;
import io.izzel.arclight.common.mixin.core.world.entity.animal.AnimalMixin;
import net.minecraft.world.entity.animal.Rabbit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Rabbit.class)
public abstract class RabbitMixin extends AnimalMixin implements RabbitBridge {

    // @formatter:off
    @Shadow public abstract void setSpeedModifier(double newSpeed);
    @Shadow int moreCarrotTicks;
    // @formatter:on

    public void initializePathFinderGoals() {
        this.setSpeedModifier(0.0D);
    }

    @Override
    public int bridge$getMoreCarrotTicks() {
        return this.moreCarrotTicks;
    }

    @Override
    public void bridge$setMoreCarrotTicks(int ticks) {
        this.moreCarrotTicks = ticks;
    }
}
