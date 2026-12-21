package io.izzel.arclight.common.mixin.core.world.entity.projectile;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.ThrownTridentBridge;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ThrownTrident.class)
public abstract class ThrownTridentMixin extends AbstractArrowMixin implements ThrownTridentBridge {

    @Shadow
    @Final
    private static EntityDataAccessor<Byte> ID_LOYALTY;

    @Shadow
    @Final
    private static EntityDataAccessor<Boolean> ID_FOIL;

    @Shadow
    private boolean dealtDamage;

    @Override
    public boolean bridge$hasDealtDamage() {
        return this.dealtDamage;
    }

    @Override
    public void bridge$setHasDealtDamage(boolean dealtDamage) {
        this.dealtDamage = dealtDamage;
    }

    @Override
    public boolean bridge$isFoil() {
        return ((ThrownTrident) (Object) this).getEntityData().get(ID_FOIL);
    }

    @Override
    public void bridge$setFoil(boolean foil) {
        ((ThrownTrident) (Object) this).getEntityData().set(ID_FOIL, foil);
    }

    @Override
    public int bridge$getLoyalty() {
        return ((ThrownTrident) (Object) this).getEntityData().get(ID_LOYALTY);
    }

    @Override
    public void bridge$setLoyalty(byte loyalty) {
        ((ThrownTrident) (Object) this).getEntityData().set(ID_LOYALTY, loyalty);
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/ThrownTrident;discard()V"))
    private void arclight$dropCause(CallbackInfo ci) {
        this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.DROP);
    }

    @Override
    public void bridge$setThrownStack(ItemStack itemStack) {
        this.pickupItemStack = itemStack;
    }
}
