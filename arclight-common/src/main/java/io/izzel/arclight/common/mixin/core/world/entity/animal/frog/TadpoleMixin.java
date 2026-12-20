package io.izzel.arclight.common.mixin.core.world.entity.animal.frog;

import io.izzel.arclight.common.bridge.core.server.level.ServerLevelBridge;
import io.izzel.arclight.common.bridge.core.world.entity.animal.frog.TadpoleBridge;
import io.izzel.arclight.common.mixin.core.world.entity.PathfinderMobMixin;
import io.izzel.arclight.mixin.Decorate;
import io.izzel.arclight.mixin.DecorationOps;
import io.izzel.arclight.mixin.Local;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.animal.frog.Frog;
import net.minecraft.world.entity.animal.frog.Tadpole;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Tadpole.class)
public abstract class TadpoleMixin extends PathfinderMobMixin implements TadpoleBridge {

    // @formatter:off
    @Shadow protected abstract void setAge(int i);
    // @formatter:on

    @Unique
    private boolean arclight$ageLocked;

    @Override
    public boolean bridge$getAgeLock() {
        return this.arclight$ageLocked;
    }

    @Override
    public void bridge$setAgeLock(boolean ageLocked) {
        this.arclight$ageLocked = ageLocked;
    }

    @Redirect(method = "aiStep", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/animal/frog/Tadpole;setAge(I)V"))
    private void arclight$ageIfUnlocked(Tadpole tadpole, int age) {
        if (!this.arclight$ageLocked) {
            this.setAge(age);
        }
    }

    @Inject(method = "ageUp(I)V", at = @At("HEAD"), cancellable = true)
    private void arclight$lockAgeUp(int offset, CallbackInfo ci) {
        if (this.arclight$ageLocked) {
            ci.cancel();
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
    private void arclight$writeAgeLocked(CompoundTag compound, CallbackInfo ci) {
        compound.putBoolean("AgeLocked", this.arclight$ageLocked);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
    private void arclight$readAgeLocked(CompoundTag compound, CallbackInfo ci) {
        this.arclight$ageLocked = compound.getBoolean("AgeLocked");
    }

    @Inject(method = "saveToBucketTag", at = @At("RETURN"))
    private void arclight$writeBucketAgeLocked(ItemStack stack, CallbackInfo ci) {
        CustomData.update(
            DataComponents.BUCKET_ENTITY_DATA,
            stack,
            tag -> tag.putBoolean("AgeLocked", this.arclight$ageLocked)
        );
    }

    @Inject(method = "loadFromBucketTag", at = @At("RETURN"))
    private void arclight$readBucketAgeLocked(CompoundTag tag, CallbackInfo ci) {
        this.arclight$ageLocked = tag.getBoolean("AgeLocked");
    }

    @Inject(method = "ageUp()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/animal/frog/Tadpole;discard()V"))
    private void arclight$ageUp(CallbackInfo ci) {
        this.bridge$pushEntityRemoveCause(EntityRemoveEvent.Cause.TRANSFORMATION);
    }

    @Decorate(method = "ageUp()V", inject = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/animal/frog/Tadpole;playSound(Lnet/minecraft/sounds/SoundEvent;FF)V"))
    private void arclight$transform(@Local(ordinal = -1) Frog frog) throws Throwable {
        if (CraftEventFactory.callEntityTransformEvent((Tadpole) (Object) this, frog, org.bukkit.event.entity.EntityTransformEvent.TransformReason.METAMORPHOSIS).isCancelled()) {
            this.setAge(0); // Sets the age to 0 for avoid a loop if the event is canceled
            DecorationOps.cancel().invoke();
            return;
        } else {
            ((ServerLevelBridge) this.level()).bridge$pushAddEntityReason(CreatureSpawnEvent.SpawnReason.METAMORPHOSIS);
        }
        DecorationOps.blackhole().invoke();
    }
}
