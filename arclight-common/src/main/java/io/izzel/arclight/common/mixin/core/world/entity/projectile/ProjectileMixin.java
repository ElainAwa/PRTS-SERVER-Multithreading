package io.izzel.arclight.common.mixin.core.world.entity.projectile;

import io.izzel.arclight.common.bridge.core.world.entity.projectile.ProjectileBridge;
import io.izzel.arclight.common.mixin.core.world.entity.EntityMixin;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileDeflection;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.bukkit.craftbukkit.v.entity.CraftEntity;
import org.bukkit.craftbukkit.v.event.CraftEventFactory;
import org.bukkit.projectiles.ProjectileSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

@Mixin(Projectile.class)
public abstract class ProjectileMixin extends EntityMixin implements ProjectileBridge {

    // @formatter:off
    @Shadow @Nullable public abstract Entity getOwner();
    @Shadow protected void onHit(HitResult result) { }
    @Shadow protected abstract ProjectileDeflection hitTargetOrDeflectSelf(HitResult hitResult);
    @Shadow public abstract boolean deflect(ProjectileDeflection projectileDeflection, @org.jetbrains.annotations.Nullable Entity entity, @org.jetbrains.annotations.Nullable Entity entity2, boolean bl);
    @Shadow private boolean leftOwner;
    @Shadow private boolean hasBeenShot;
    @Shadow private java.util.UUID ownerUUID;
    @Shadow protected abstract boolean canHitEntity(Entity entity);
    @Shadow protected abstract void onHitEntity(EntityHitResult hitResult);
    // @formatter:on

    @Override
    public boolean bridge$hasLeftOwner() {
        return this.leftOwner;
    }

    @Override
    public void bridge$setLeftOwner(boolean leftOwner) {
        this.leftOwner = leftOwner;
    }

    @Override
    public boolean bridge$hasBeenShot() {
        return this.hasBeenShot;
    }

    @Override
    public void bridge$setHasBeenShot(boolean beenShot) {
        this.hasBeenShot = beenShot;
    }

    @Override
    public java.util.UUID bridge$getOwnerUUID() {
        return this.ownerUUID;
    }

    @Override
    public boolean bridge$canHitEntity(Entity entity) {
        return this.canHitEntity(entity);
    }

    @Override
    public void bridge$hitEntity(EntityHitResult hitResult) {
        this.hitTargetOrDeflectSelf(hitResult);
    }

    @Inject(method = "setOwner", at = @At("RETURN"))
    private void arclight$updateSource(Entity entityIn, CallbackInfo ci) {
        if (entityIn != null) {
            CraftEntity entity = entityIn.bridge$getBukkitEntity();
            if (entity instanceof ProjectileSource) {
                this.projectileSource = ((ProjectileSource) entity);
            }
        }
    }

    protected boolean hitCancelled = false;

    @Inject(method = "onHitBlock", cancellable = true, at = @At("HEAD"))
    private void arclight$cancelBlockHit(BlockHitResult result, CallbackInfo ci) {
        if (hitCancelled) {
            ci.cancel();
        }
    }

    @Inject(method = "hitTargetOrDeflectSelf", cancellable = true, at = @At("HEAD"))
    private void arclight$hitEvent(HitResult hitResult, CallbackInfoReturnable<ProjectileDeflection> cir) {
        org.bukkit.event.entity.ProjectileHitEvent event = CraftEventFactory.callProjectileHitEvent((Projectile) (Object) this, hitResult);
        this.hitCancelled = event != null && event.isCancelled();
        if (!(hitResult.getType() == HitResult.Type.BLOCK || !this.hitCancelled)) {
            cir.setReturnValue(ProjectileDeflection.NONE);
        }
    }
}
