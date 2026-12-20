package io.izzel.arclight.common.mixin.core.world.entity.animal.horse;

import io.izzel.arclight.common.bridge.core.world.entity.animal.horse.LlamaBridge;
import net.minecraft.world.entity.animal.horse.Llama;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(Llama.class)
public abstract class LlamaMixin extends AbstractHorseMixin implements LlamaBridge {

    // @formatter:off
    @Shadow private void setStrength(int p_30841_) {}
    @Shadow private Llama caravanTail;
    // @formatter:on

    public void setStrengthPublic(int i) {
        this.setStrength(i);
    }

    @Override
    public Llama bridge$getCaravanTail() {
        return this.caravanTail;
    }
}
